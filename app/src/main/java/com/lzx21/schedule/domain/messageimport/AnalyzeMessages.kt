package com.lzx21.schedule.domain.messageimport

import com.lzx21.schedule.domain.time.EventRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One shared analysis gate; retry tokens keep late responses from replacing newer drafts. */
class AnalyzeMessages(private val repository: MessageRepository, private val extractor: MessageExtractor) {
    private val gate = Mutex()
    suspend fun run(input: MessageInput, defaultDuration: Int): String {
        if (!input.isValid() || defaultDuration !in 1..EventRules.MAX_DURATION) throw AiException(AiIssue.INPUT)
        if (!gate.tryLock()) throw AiException(AiIssue.BUSY)
        try {
            val batch = repository.prepare(input, defaultDuration)
            if (batch.phase != AnalysisPhase.READY) extract(batch)
            return batch.id
        } finally { gate.unlock() }
    }

    suspend fun runQueued(begin: suspend () -> MessageBatch?, canSend: () -> Boolean): MessageBatch? = gate.withLock {
        if (!canSend()) return@withLock null
        val batch = begin() ?: return@withLock null
        if (!canSend()) {
            repository.fail(batch, AiIssue.CANCELLED)
            return@withLock null
        }
        extract(batch)
        batch
    }

    private suspend fun extract(batch: MessageBatch) {
        try {
            val suggestions = extractor.extract(MessageInput(batch.text, batch.date))
            currentCoroutineContext().ensureActive()
            if (!repository.finish(batch, suggestions)) throw AiException(AiIssue.STORAGE)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { repository.fail(batch, AiIssue.CANCELLED) }
            throw cancelled
        } catch (failure: Exception) {
            val issue = (failure as? AiException)?.issue ?: AiIssue.NETWORK
            repository.fail(batch, issue)
            throw AiException(issue)
        }
    }
}
