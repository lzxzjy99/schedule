package com.lzx21.schedule.platform.refresh

import com.lzx21.schedule.domain.importer.*
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.repository.*
import java.time.Clock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

data class PendingSchoolReview(
    val plan: CourseImportPlan,
    val semesterLabels: List<String>,
)

class TimetableRefresher(
    private val settings: SettingsRepository,
    private val timetables: TimetableRepository,
    private val fetch: suspend ((SyncStage) -> Unit) -> SchoolFetch,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val gate = Mutex()
    private val mutableProgress = MutableStateFlow(SyncProgress())
    val progress = mutableProgress.asStateFlow()
    private val mutableReview = MutableStateFlow<PendingSchoolReview?>(null)
    val pendingReview = mutableReview.asStateFlow()
    private var running: Job? = null

    fun cancel() { running?.cancel() }
    suspend fun cancelAndJoin() { running?.cancelAndJoin() }
    fun clearPendingReview() { mutableReview.value = null }

    suspend fun run(
        periodic: Boolean = false,
        automatic: Boolean = false,
        captured: SchoolFetch.Captured? = null,
        expectedSettings: AppSettings? = null,
    ): RefreshOutcome? = coroutineScope {
        if (!gate.tryLock()) return@coroutineScope null
        running = coroutineContext[Job]
        try {
            val config = settings.current()
            if (expectedSettings != null && config != expectedSettings) return@coroutineScope RefreshOutcome.FAILED
            if (periodic && config.refreshMinutes == 0) return@coroutineScope null
            if (automatic || periodic) {
                val last = settings.refreshStatus.first()
                if (last.semesterId == config.semester.id && (last.outcome == RefreshOutcome.LOGIN_REQUIRED ||
                    last.attemptedAt?.let { clock.millis() - it < 15 * 60_000 } == true)) return@coroutineScope null
            }
            settings.recordRefresh(config, RefreshOutcome.RUNNING, clock.millis())
            mutableProgress.value = SyncProgress().advance(SyncStage.PREPARING)
            var statusConfig = config
            try {
                val outcome = when (val result = captured ?: fetch { mutableProgress.value = mutableProgress.value.advance(it) }) {
                    SchoolFetch.LoginRequired -> RefreshOutcome.LOGIN_REQUIRED
                    SchoolFetch.Failed -> RefreshOutcome.FAILED
                    is SchoolFetch.Captured -> {
                        mutableProgress.value = mutableProgress.value.advance(SyncStage.SAVING)
                        val plan = result.plan ?: withContext(Dispatchers.Default) {
                            BitCourseParser.parse(result.snapshot, config.semester)
                        }
                        val read = timetables.state.first { it !is TimetableRead.Loading }
                        if (read !is TimetableRead.Ready || settings.current() != config) RefreshOutcome.FAILED
                        else when (RefreshPolicy.decide(read.value, plan)) {
                            RefreshDecision.REVIEW -> {
                                mutableReview.value = PendingSchoolReview(plan, result.semesterLabels)
                                RefreshOutcome.REVIEW_REQUIRED
                            }
                            RefreshDecision.UNCHANGED -> {
                                mutableReview.value = null
                                RefreshOutcome.UNCHANGED
                            }
                            RefreshDecision.APPLY -> if (!SemesterLabels.matches(result.semesterLabels, config)) {
                                mutableReview.value = PendingSchoolReview(plan, result.semesterLabels)
                                RefreshOutcome.REVIEW_REQUIRED
                            } else when (timetables.replaceSchoolImport(plan, read.value?.revision, false)) {
                                ImportSaveResult.SAVED -> {
                                    if (plan.calendarBeforeSync != null) {
                                        statusConfig = config.copy(weekOneMonday = plan.semester.weekOneMonday,
                                            revision = config.revision + 1)
                                    }
                                    mutableReview.value = null
                                    RefreshOutcome.UPDATED
                                }
                                ImportSaveResult.FAILED -> RefreshOutcome.FAILED
                                else -> {
                                    mutableReview.value = PendingSchoolReview(plan, result.semesterLabels)
                                    RefreshOutcome.REVIEW_REQUIRED
                                }
                            }
                        }
                    }
                }
                mutableProgress.value = mutableProgress.value.copy(failedAt = mutableProgress.value.stage.takeIf {
                    outcome == RefreshOutcome.FAILED || outcome == RefreshOutcome.LOGIN_REQUIRED
                })
                if (!settings.recordRefresh(statusConfig, outcome, clock.millis())) null
                else {
                    if (outcome in setOf(RefreshOutcome.UPDATED, RefreshOutcome.UNCHANGED))
                        mutableProgress.value = mutableProgress.value.copy(percent = 100)
                    outcome
                }
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) { settings.recordRefresh(config, RefreshOutcome.FAILED, clock.millis()) }
                throw cancelled
            } catch (_: Exception) {
                mutableProgress.value = mutableProgress.value.copy(failedAt = mutableProgress.value.stage)
                RefreshOutcome.FAILED.takeIf { settings.recordRefresh(config, it, clock.millis()) }
            } finally {
                mutableProgress.value = mutableProgress.value.copy(stage = null)
            }
        } finally {
            running = null
            gate.unlock()
        }
    }
}
