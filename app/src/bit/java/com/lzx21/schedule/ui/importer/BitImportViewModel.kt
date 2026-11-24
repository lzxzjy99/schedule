package com.lzx21.schedule.ui.importer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.domain.importer.BitCourseParser
import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.importer.SemesterLabels
import com.lzx21.schedule.domain.importer.TimetableSnapshot
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.model.Semester
import com.lzx21.schedule.domain.repository.ImportSaveResult
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.repository.TimetableRepository
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import com.lzx21.schedule.platform.importer.CaptureIssue
import com.lzx21.schedule.platform.importer.CaptureResult
import com.lzx21.schedule.platform.refresh.PendingSchoolReview
import com.lzx21.schedule.platform.refresh.SchoolFetch
import com.lzx21.schedule.platform.refresh.SyncStage
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImportConfirmation(val plan: CourseImportPlan, val previous: SavedTimetable?, val reviewedWarnings: Boolean)

data class BitImportUiState(
    val reading: Boolean = false,
    val snapshot: TimetableSnapshot? = null,
    val issue: CaptureIssue? = null,
    val loginRequired: Boolean = false,
    val plan: CourseImportPlan? = null,
    val existing: SavedTimetable? = null,
    val storageReady: Boolean = false,
    val reviewedWarnings: Boolean = false,
    val semesterMismatch: Boolean = false,
    val semesterUnverified: Boolean = false,
    val confirmation: ImportConfirmation? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveResult: ImportSaveResult? = null,
    val semester: Semester = BitAcademicCalendar.semester,
)

class BitImportViewModel(
    private val repository: TimetableRepository,
    private val settings: SettingsRepository,
    private val parsingDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.systemUTC(),
    private val fetchDirect: (suspend ((SyncStage) -> Unit) -> SchoolFetch)? = null,
    initialReview: PendingSchoolReview? = null,
    private val onSavedClearReview: () -> Unit = {},
) : ViewModel() {
    private val mutableState = MutableStateFlow(BitImportUiState())
    val state = mutableState.asStateFlow()
    private var parserJob: Job? = null

    init {
        viewModelScope.launch {
            combine(repository.state, settings.state) { read, config -> read to config }
                .catch { mutableState.update { it.copy(storageReady = false) } }
                .collect { (read, config) ->
                    mutableState.update {
                        it.copy(
                            storageReady = read is TimetableRead.Ready,
                            existing = (read as? TimetableRead.Ready)?.value?.takeIf { saved -> saved.semester == config.semester },
                            semester = config.semester,
                        )
                    }
                }
        }
        if (initialReview != null) {
            onCapture(CaptureResult.Success(initialReview.plan.snapshot, initialReview.semesterLabels, initialReview.plan))
        }
    }

    fun fetchNow() {
        val loader = fetchDirect ?: return
        if (state.value.reading || state.value.saving) return
        parserJob?.cancel()
        mutableState.update {
            it.copy(reading = true, issue = null, loginRequired = false, saveResult = null)
        }
        parserJob = viewModelScope.launch {
            when (val result = loader {}) {
                is SchoolFetch.Captured -> {
                    onCapture(CaptureResult.Success(result.snapshot, result.semesterLabels, result.plan))
                }
                SchoolFetch.LoginRequired -> {
                    mutableState.update { it.copy(reading = false, loginRequired = true) }
                }
                SchoolFetch.Failed -> {
                    mutableState.update { it.copy(reading = false, issue = CaptureIssue.WEB_ERROR) }
                }
            }
        }
    }

    fun onIssue(issue: CaptureIssue) {
        mutableState.update { it.copy(reading = false, issue = issue) }
    }

    fun onCapture(result: CaptureResult) {
        if (result is CaptureResult.Failure) {
            onIssue(result.issue)
            return
        }
        result as CaptureResult.Success
        parserJob?.cancel()
        val semester = result.prebuiltPlan?.semester ?: state.value.semester
        val found = result.semesterLabels?.let(SemesterLabels::extract)
        val expected = SemesterLabels.extract(listOf(semester.name))
        val prebuilt = result.prebuiltPlan
        mutableState.update {
            it.copy(
                reading = prebuilt == null,
                snapshot = result.snapshot,
                plan = prebuilt,
                loginRequired = false,
                reviewedWarnings = false,
                saveResult = null,
                issue = null,
                confirmation = null,
                semesterMismatch = !found.isNullOrEmpty() && found != expected,
                semesterUnverified = result.semesterLabels != null && found.isNullOrEmpty(),
            )
        }
        if (prebuilt == null) {
            parserJob = viewModelScope.launch {
                val plan = withContext(parsingDispatcher) { BitCourseParser.parse(result.snapshot, semester) }
                mutableState.update { it.copy(reading = false, plan = plan) }
            }
        }
    }

    fun returnToPage() {
        if (state.value.saving) return
        parserJob?.cancel()
        mutableState.update {
            it.copy(
                snapshot = null,
                plan = null,
                reading = false,
                issue = null,
                loginRequired = false,
                confirmation = null,
                saveResult = null,
                reviewedWarnings = false,
                semesterMismatch = false,
                semesterUnverified = false,
            )
        }
    }

    fun reviewWarnings(value: Boolean) {
        mutableState.update { it.copy(reviewedWarnings = value) }
    }

    fun requestSave() {
        val current = state.value
        val plan = current.plan ?: return
        if (current.saving || !current.storageReady || !plan.isValidForSave() || current.semesterMismatch) return
        if ((current.semesterUnverified || plan.unresolved.isNotEmpty() || plan.conflicts.isNotEmpty()) && !current.reviewedWarnings) return
        mutableState.update {
            it.copy(confirmation = ImportConfirmation(plan, current.existing, current.reviewedWarnings), saveResult = null)
        }
    }

    fun dismissConfirmation() {
        if (!state.value.saving) mutableState.update { it.copy(confirmation = null) }
    }

    fun confirmSave() {
        val current = state.value
        val confirmation = current.confirmation ?: return
        if (current.saving) return
        mutableState.update { it.copy(saving = true, saveResult = null) }
        viewModelScope.launch {
            val result = repository.replaceSchoolImport(confirmation.plan, confirmation.previous?.revision, confirmation.reviewedWarnings)
            if (result == ImportSaveResult.SAVED) {
                onSavedClearReview()
                try {
                    val config = settings.current()
                    if (config.semester == confirmation.plan.semester) {
                        settings.recordRefresh(config, RefreshOutcome.UPDATED, clock.millis())
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    /* Saving courses already succeeded; status must not turn that into a failure. */
                }
            }
            mutableState.update {
                it.copy(
                    saving = false,
                    saved = result == ImportSaveResult.SAVED,
                    confirmation = null,
                    saveResult = result,
                )
            }
        }
    }
}
