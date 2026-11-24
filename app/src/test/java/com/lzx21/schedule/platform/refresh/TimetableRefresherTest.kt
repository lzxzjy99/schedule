package com.lzx21.schedule.platform.refresh

import com.lzx21.schedule.*
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimetableRefresherTest {
    private val settings = FakeSettingsRepository()
    private val repository = FakeTimetableRepository()
    private val plan = coursePlan(courseText())
    private val clock = Clock.fixed(Instant.parse("2026-10-21T00:00:00Z"), ZoneOffset.UTC)
    private fun seeded() { repository.state.value = TimetableRead.Ready(SavedTimetable(plan.semester, plan.courses, plan.meetings, 1)) }
    private fun refresher(fetch: suspend () -> SchoolFetch) = TimetableRefresher(settings, repository, { fetch() }, clock)
    @Test fun `verified snapshot missing one course requires review and preserves saved timetable`() = runTest {
        val full = coursePlan(courseText(), courseText(code = "PHY10001", schedule = "1-16周,星期二,第1节,教室A"))
        val previous = SavedTimetable(full.semester, full.courses, full.meetings, 7)
        repository.state.value = TimetableRead.Ready(previous)
        assertTrue(plan.isValidForSave())
        assertEquals(RefreshOutcome.REVIEW_REQUIRED,
            refresher { SchoolFetch.Captured(plan.snapshot, listOf("2026-2027-1")) }.run())
        assertEquals(0, repository.saves)
        assertEquals(previous, (repository.state.value as TimetableRead.Ready).value)
    }
    @Test fun `verified snapshot missing one meeting of the same course requires review`() = runTest {
        val full = coursePlan(courseText(), courseText(schedule = "1-16周,星期三,第1节,教室A"))
        assertEquals(plan.courses, full.courses)
        assertEquals(plan.meetings.size + 1, full.meetings.size)
        val previous = SavedTimetable(full.semester, full.courses, full.meetings, 7)
        repository.state.value = TimetableRead.Ready(previous)
        assertTrue(plan.isValidForSave())
        assertEquals(RefreshOutcome.REVIEW_REQUIRED,
            refresher { SchoolFetch.Captured(plan.snapshot, listOf("2026-2027-1")) }.run())
        assertEquals(0, repository.saves)
        assertEquals(previous, (repository.state.value as TimetableRead.Ready).value)
    }
    @Test fun `unchanged captures do not rewrite school data`() = runTest {
        seeded()
        refresher { SchoolFetch.Captured(plan.snapshot) }.run()
        assertEquals(0, repository.saves)
        assertEquals(RefreshOutcome.UNCHANGED, settings.refreshStatus.value.outcome)
    }
    @Test fun `complete additive capture is saved using current revision`() = runTest {
        seeded()
        val expanded = coursePlan(courseText(), courseText(code = "PHY10001", schedule = "1-16周,星期二,第1节,教室A"))
        refresher { SchoolFetch.Captured(expanded.snapshot, listOf("2026-2027-1")) }.run()
        assertEquals(1, repository.saves)
        assertEquals(1L, repository.revision)
        assertFalse(repository.reviewed)
        assertEquals(RefreshOutcome.UPDATED, settings.refreshStatus.value.outcome)
    }
    @Test fun `unverified moved rules preserve the old timetable`() = runTest {
        seeded()
        val moved = coursePlan(courseText(schedule = "1-16周,星期三,第1节,教室A"))
        refresher { SchoolFetch.Captured(moved.snapshot) }.run()
        assertEquals(0, repository.saves)
        assertEquals(RefreshOutcome.REVIEW_REQUIRED, settings.refreshStatus.value.outcome)
    }
    @Test fun `verified first import saves without preview or confirmation`() = runTest {
        refresher { SchoolFetch.Captured(plan.snapshot, listOf("2026-2027-1")) }.run()
        assertEquals(1, repository.saves)
        assertNull(repository.revision)
        assertEquals(RefreshOutcome.UPDATED, settings.refreshStatus.value.outcome)
    }
    @Test fun `verified changed school table can replace old meetings automatically`() = runTest {
        seeded()
        val moved = coursePlan(courseText(schedule = "1-16周,星期三,第1节,教室A"))
        refresher { SchoolFetch.Captured(moved.snapshot, listOf("2026-2027-1")) }.run()
        assertEquals(1, repository.saves)
        assertEquals(1L, repository.revision)
        assertEquals(RefreshOutcome.UPDATED, settings.refreshStatus.value.outcome)
    }
    @Test fun `automatic login failures wait for explicit retry and successful opens have a cooldown`() = runTest {
        seeded()
        var calls = 0
        val runner = refresher { calls++; SchoolFetch.LoginRequired }
        runner.run(automatic = true)
        runner.run(automatic = true)
        assertEquals(1, calls)
        runner.run()
        assertEquals(2, calls)
        settings.refreshStatus.value = RefreshStatus(settings.current().semester.id, RefreshOutcome.UPDATED, clock.millis(), clock.millis())
        runner.run(automatic = true)
        assertEquals(2, calls)
        assertEquals(0, repository.saves)
    }
    @Test fun `login and capture failures preserve courses and report actual state`() = runTest {
        seeded()
        refresher { SchoolFetch.LoginRequired }.run()
        assertEquals(RefreshOutcome.LOGIN_REQUIRED, settings.refreshStatus.value.outcome)
        refresher { SchoolFetch.Failed }.run()
        assertEquals(RefreshOutcome.FAILED, settings.refreshStatus.value.outcome)
        assertEquals(0, repository.saves)
    }
    @Test fun `empty or unrecognized captures require review without overwriting`() = runTest {
        seeded()
        refresher { SchoolFetch.Captured(courseSnapshot("无法识别的原文")) }.run()
        assertEquals(0, repository.saves)
        assertEquals(RefreshOutcome.REVIEW_REQUIRED, settings.refreshStatus.value.outcome)
    }
    @Test fun `unverified or other semester labels cannot authorize automatic changes`() = runTest {
        seeded()
        val expanded = coursePlan(courseText(), courseText(code = "PHY10001", schedule = "1-16周,星期二,第1节,教室A"))
        listOf(emptyList(), listOf("2026-2027-2")).forEach { labels ->
            refresher { SchoolFetch.Captured(expanded.snapshot, labels) }.run()
            assertEquals(RefreshOutcome.REVIEW_REQUIRED, settings.refreshStatus.value.outcome)
            assertEquals(0, repository.saves)
        }
    }
    @Test fun `disabled periodic checks never load school pages`() = runTest {
        var calls = 0
        refresher { calls++; SchoolFetch.Failed }.run(periodic = true)
        assertEquals(0, calls)
        assertEquals(RefreshOutcome.NEVER, settings.refreshStatus.value.outcome)
    }
    @Test fun `settings changed while loading discard result and cannot overwrite status`() = runTest {
        seeded()
        refresher {
            settings.save(settings.current().copy(term = 2))
            settings.refreshStatus.value = RefreshStatus()
            SchoolFetch.Captured(plan.snapshot)
        }.run()
        assertEquals(0, repository.saves)
        assertEquals(RefreshOutcome.NEVER, settings.refreshStatus.value.outcome)
    }
    @Test fun `concurrent checks share one fetch and cancellation leaves a failure state`() = runTest {
        val waiting = CompletableDeferred<Unit>()
        var calls = 0
        val runner = refresher { calls++; waiting.await(); SchoolFetch.Failed }
        val first = launch { runner.run() }
        runCurrent()
        runner.run()
        assertEquals(1, calls)
        first.cancelAndJoin()
        assertEquals(RefreshOutcome.FAILED, settings.refreshStatus.value.outcome)
    }

    @Test fun `stage is visible cancellation releases the gate and explicit retry works`() = runTest {
        var calls = 0
        val runner = TimetableRefresher(settings, repository, { report ->
            calls++
            report(SyncStage.OPENING)
            if (calls == 1) awaitCancellation() else SchoolFetch.Failed
        }, clock)
        val first = launch { runner.run() }
        runCurrent()
        assertEquals(SyncStage.OPENING, runner.progress.value.stage)
        runner.cancel()
        first.join()
        assertTrue(first.isCancelled)
        assertNull(runner.progress.value.stage)
        runner.run()
        assertEquals(2, calls)
        assertEquals(SyncStage.OPENING, runner.progress.value.failedAt)
        assertEquals(RefreshOutcome.FAILED, settings.refreshStatus.value.outcome)
    }
    @Test fun `visible official capture uses existing save policy without a second network request`() = runTest {
        val runner = refresher { error("Visible capture must not refetch") }
        val outcome = runner.run(captured = SchoolFetch.Captured(plan.snapshot, listOf("2026-2027-1")),
            expectedSettings = settings.current())
        assertEquals(RefreshOutcome.UPDATED, outcome)
        assertEquals(1, repository.saves)
        assertFalse(repository.reviewed)
    }
    @Test fun `visible capture bound to old settings cannot overwrite courses or current refresh status`() = runTest {
        seeded()
        val expected = settings.current()
        settings.save(expected.copy(term = 2))
        val outcome = refresher { error("No request") }.run(
            captured = SchoolFetch.Captured(plan.snapshot, listOf("2026-2027-1")), expectedSettings = expected)
        assertEquals(RefreshOutcome.FAILED, outcome)
        assertEquals(0, repository.saves)
        assertEquals(RefreshOutcome.NEVER, settings.refreshStatus.value.outcome)
    }
    @Test fun `wrong semester in a visible capture follows review policy and preserves old data`() = runTest {
        seeded()
        val moved = coursePlan(courseText(schedule = "1-16周,星期三,第1节,教室A"))
        val outcome = refresher { error("No request") }.run(
            captured = SchoolFetch.Captured(moved.snapshot, listOf("2026-2027-2")), expectedSettings = settings.current())
        assertEquals(RefreshOutcome.REVIEW_REQUIRED, outcome)
        assertEquals(0, repository.saves)
    }

    @Test fun `opening school page cancels even a check still loading settings and releases its gate`() = runTest {
        val waiting = CompletableDeferred<Unit>()
        var delaySettings = true
        val slow = object : SettingsRepository by settings {
            override suspend fun current(): AppSettings {
                if (delaySettings) waiting.await()
                return settings.current()
            }
        }
        val runner = TimetableRefresher(slow, repository, { SchoolFetch.LoginRequired }, clock)
        val first = launch { runner.run() }
        runCurrent()
        runner.cancelAndJoin()
        assertTrue(first.isCancelled)
        delaySettings = false
        assertEquals(RefreshOutcome.LOGIN_REQUIRED, runner.run())
    }

    @Test fun `percentage never regresses and only successful persisted completion reaches one hundred`() = runTest {
        var observed = SyncProgress().advance(SyncStage.READING)
        observed = observed.advance(SyncStage.LOGIN)
        assertEquals(85, observed.percent)
        val failed = refresher { SchoolFetch.Failed }
        failed.run()
        assertTrue(failed.progress.value.percent < 100)
        val success = refresher { SchoolFetch.Captured(plan.snapshot, listOf("2026-2027-1")) }
        assertEquals(RefreshOutcome.UPDATED, success.run())
        assertEquals(100, success.progress.value.percent)
        assertNull(success.progress.value.stage)
    }

}
