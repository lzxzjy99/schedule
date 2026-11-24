package com.lzx21.schedule.messages

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lzx21.schedule.CoreAppHost
import com.lzx21.schedule.data.RoomMessageRepository
import com.lzx21.schedule.domain.messageimport.AiException
import com.lzx21.schedule.domain.messageimport.AiIssue
import com.lzx21.schedule.domain.messageimport.AnalyzeMessages
import com.lzx21.schedule.domain.messageimport.MessageInput
import com.lzx21.schedule.domain.messageimport.MessageSource
import com.lzx21.schedule.platform.ai.AiSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ChatNotificationAutomation(
    private val context: Context,
    private val repository: RoomMessageRepository,
    private val analyzer: AnalyzeMessages,
    private val ai: AiSettings,
) {
    val settings = ChatNotificationSettings(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val drainLock = Mutex()
    private val wakeup = Channel<Unit>(Channel.CONFLATED)
    private val zone = ZoneId.of("Asia/Shanghai")
    @Volatile private var pauseUntil = 0L

    init {
        scope.launch { for (signal in wakeup) drainSafely() }
        scope.launch {
            settings.state.collect {
                val captureEnabled = it.permission && it.sources.isNotEmpty()
                val keepRecovery = captureEnabled || runCatching { repository.hasCaptured() }.getOrDefault(false)
                scheduleRecovery(keepRecovery)
                wakeup.trySend(Unit)
            }
        }
    }

    fun refresh() = settings.refresh()

    fun keyChanged() {
        pauseUntil = 0L
        wakeup.trySend(Unit)
    }

    fun capture(source: MessageSource, text: String, time: Long) {
        scope.launch {
            try {
                if (!settings.canCapture(source, time)) return@launch
                val date = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
                val since = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
                if (repository.enqueue(MessageInput(text, date), source, ai.defaultDuration, since, DAILY_LIMIT)) wakeup.trySend(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A transient storage failure must leave the system notification listener available.
            }
        }
    }

    suspend fun drainSafely() {
        try {
            drainLock.withLock {
                repository.pruneCaptured(Instant.now().minus(RETENTION_DAYS, ChronoUnit.DAYS).toEpochMilli())
                val state = settings.state.value
                val captureEnabled = state.permission && state.sources.isNotEmpty()
                scheduleRecovery(captureEnabled || repository.hasCaptured())
                if (!state.cloud || !online() || System.currentTimeMillis() < pauseUntil ||
                    !ai.configured()) return@withLock
                for (waiting in repository.queued(state.sources.keys)) {
                    if (!settings.canSend(waiting.source, waiting.createdAt)) continue
                    val batch = try {
                        analyzer.runQueued({ repository.beginQueued(waiting.id) }) {
                            settings.canSend(waiting.source, waiting.createdAt)
                        }
                            ?: continue
                    } catch (failure: AiException) {
                        if (failure.issue in pauseFor) {
                            pauseUntil = System.currentTimeMillis() + RECOVERY_INTERVAL
                            break
                        }
                        continue
                    }
                    val draft = repository.draftsFor(batch.id).singleOrNull() ?: continue
                    if (settings.state.value.autoAdd && settings.canSend(batch.source, batch.createdAt) &&
                        NotificationScheduleRules.canAutoAdd(batch, draft, LocalDateTime.now(zone))) {
                        repository.confirm(draft.id, draft.event(batch.date), emptyList())
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep queued rows for the next system run or a manual retry.
        }
    }

    private fun online(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return false
        return manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun scheduleRecovery(enabled: Boolean) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!enabled) {
            scheduler.cancel(JOB_ID)
        } else if (scheduler.getPendingJob(JOB_ID) == null) {
            scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, ChatRecognitionJob::class.java))
                .setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(RECOVERY_INTERVAL).build())
        }
    }

    companion object {
        const val DAILY_LIMIT = 30
        const val RETENTION_DAYS = 7L
        private const val JOB_ID = 21931
        private const val RECOVERY_INTERVAL = 15 * 60 * 1000L
        private val pauseFor = setOf(AiIssue.NETWORK, AiIssue.AUTH, AiIssue.RATE_LIMIT, AiIssue.KEY_REQUIRED, AiIssue.KEY_UNAVAILABLE)
    }
}

class ChatRecognitionJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            (application as CoreAppHost).coreContainer.chatNotifications.drainSafely()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }
}
