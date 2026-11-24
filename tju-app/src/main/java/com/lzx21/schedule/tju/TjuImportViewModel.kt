package com.lzx21.schedule.tju

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.repository.ImportSaveResult
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.domain.repository.TimetableRead
import com.lzx21.schedule.domain.repository.TimetableRepository
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class TjuPreview(val plan: CourseImportPlan, val previous: SavedTimetable?) {
    fun weekToShow(today: LocalDate): Int {
        val currentWeek = BitAcademicCalendar.weekOf(today, plan.semester)
        return plan.meetings.asSequence().flatMap { it.weeks.asSequence() }
            .minWith(compareBy<Int>({ abs(it - currentWeek) }, { it }))
    }
}
internal data class TjuImportState(
    val settings: AppSettings? = null,
    val stage: TjuStage? = null,
    val image: ByteArray? = null,
    val preview: TjuPreview? = null,
    val issue: TjuProblem? = null,
    val formatPart: TjuFormatPart? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
)

internal class TjuImportViewModel(
    private val settings: SettingsRepository,
    private val timetables: TimetableRepository,
    private val record: (TjuImportCheckpoint) -> Unit,
    private val newSchool: () -> TjuSchool = { TjuSchool() },
) : ViewModel() {
    private val mutableState = MutableStateFlow(TjuImportState())
    val state = mutableState.asStateFlow()
    private var school: TjuSchool? = null
    private var challenge: TjuChallenge? = null
    private var submitted = false
    private var active: Job? = null

    init { connect() }

    fun connect() {
        if (state.value.stage != null || state.value.saving) return
        val old = state.value
        mutableState.value = TjuImportState(settings = old.settings, stage = TjuStage.CONNECTING)
        challenge = null
        school = null
        launch {
            val selected = settings.current()
            val session = newSchool()
            val loaded = session.challenge()
            school = session
            challenge = loaded
            mutableState.value = TjuImportState(settings = selected, image = loaded.image)
        }
    }

    fun refreshCode() {
        val session = school ?: return
        val old = state.value
        val current = challenge ?: return
        if (old.stage != null || old.preview != null) return
        mutableState.value = old.copy(stage = TjuStage.CONNECTING, issue = null, formatPart = null, image = null)
        launch {
            val image = session.captcha(current.form)
            challenge = TjuChallenge(current.form, image)
            mutableState.value = old.copy(image = image, issue = null)
        }
    }

    fun submit(account: String, password: String, code: String) {
        val session = school ?: return
        val current = challenge ?: return
        val old = state.value
        val selected = old.settings ?: return
        if (old.stage != null || old.preview != null) return
        challenge = null
        submitted = true
        record(TjuImportCheckpoint.AUTHENTICATING)
        mutableState.value = old.copy(stage = TjuStage.SIGNING_IN, issue = null, formatPart = null, image = null)
        launch {
            val plan = session.import(current, account.trim(), password.trim(), code.trim(), selected) {
                if (it == TjuStage.READING) record(TjuImportCheckpoint.READING)
                mutableState.value = state.value.copy(stage = it)
            }
            if (settings.current().semester != selected.semester) throw TjuFailure(TjuProblem.SEMESTER)
            val previous = timetables.state.first { it !is TimetableRead.Loading } as? TimetableRead.Ready
                ?: throw TjuFailure(TjuProblem.STORAGE)
            school = null
            record(TjuImportCheckpoint.REVIEW)
            mutableState.value = old.copy(image = null, preview = TjuPreview(plan, previous.value), issue = null)
        }
    }

    fun save(reviewedConflicts: Boolean) {
        val old = state.value
        val preview = old.preview ?: return
        if (old.saving || old.saved) return
        record(TjuImportCheckpoint.SAVING)
        mutableState.value = old.copy(saving = true, issue = null)
        viewModelScope.launch {
            val result = timetables.replaceSchoolImport(preview.plan, preview.previous?.revision, reviewedConflicts)
            record(if (result == ImportSaveResult.SAVED) TjuImportCheckpoint.SAVED else TjuImportCheckpoint.FAILED)
            mutableState.value = when (result) {
                ImportSaveResult.SAVED -> old.copy(saved = true, issue = null)
                ImportSaveResult.STALE -> TjuImportState(settings = old.settings, issue = TjuProblem.STORAGE)
                else -> old.copy(issue = TjuProblem.STORAGE)
            }
        }
    }

    fun abandon() {
        if (submitted && !state.value.saved) {
            active?.cancel()
            record(TjuImportCheckpoint.CANCELLED)
        }
    }

    private fun launch(action: suspend () -> Unit) {
        active = viewModelScope.launch {
            try {
                if (withTimeoutOrNull(90_000) { action(); true } == null) throw TjuFailure(TjuProblem.NETWORK)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                // Only recover from parser failures during a school read. Other JVM errors must propagate.
                val parser = state.value.stage == TjuStage.READING &&
                    (failure is LinkageError || failure is StackOverflowError)
                if (failure !is Exception && !parser) throw failure
                school = null
                challenge = null
                if (submitted) record(TjuImportCheckpoint.FAILED)
                val known = failure as? TjuFailure
                mutableState.value = state.value.copy(stage = null, image = null,
                    issue = known?.problem ?: if (parser) TjuProblem.FORMAT else TjuProblem.NETWORK,
                    formatPart = known?.formatPart ?: if (parser) TjuFormatPart.RULES else null)
            }
        }
    }
}
