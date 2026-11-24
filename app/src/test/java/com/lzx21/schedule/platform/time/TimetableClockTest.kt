package com.lzx21.schedule.platform.time

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.MutableClock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class TimetableClockTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-10-21T01:54:59Z"), ZoneId.of("America/New_York"))

    @Test fun `minute date and manual time changes publish fresh school time`() = runTest {
        val seen = mutableListOf<LocalDateTime>()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { timetableTime(context, clock).collect { seen += it } }
        runCurrent()
        assertEquals(LocalDateTime.parse("2026-10-21T09:54:59"), seen.last())
        clock.current = Instant.parse("2026-10-21T01:55:00Z")
        broadcast(Intent.ACTION_TIME_TICK)
        runCurrent()
        assertEquals(LocalDateTime.parse("2026-10-21T09:55:00"), seen.last())
        clock.current = Instant.parse("2026-10-21T16:00:00Z")
        broadcast(Intent.ACTION_DATE_CHANGED)
        runCurrent()
        assertEquals(LocalDateTime.parse("2026-10-22T00:00:00"), seen.last())
        clock.current = Instant.parse("2026-10-20T23:00:00Z")
        broadcast(Intent.ACTION_TIME_CHANGED)
        runCurrent()
        assertEquals(LocalDateTime.parse("2026-10-21T07:00:00"), seen.last())
        // Device timezone changes keep the school's zone and duplicate values don't redraw.
        val count = seen.size
        broadcast(Intent.ACTION_TIMEZONE_CHANGED)
        runCurrent()
        assertEquals(count, seen.size)
        job.cancelAndJoin()
    }

    @Test fun `stopping collection removes receiver and resuming reads immediately without a tick`() = runTest {
        val app = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
        val baseline = app.registeredReceivers.size
        val seen = mutableListOf<LocalDateTime>()
        val updates = timetableTime(context, clock)
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { updates.collect { seen += it } }
        runCurrent()
        assertEquals(baseline + 1, app.registeredReceivers.size)
        job.cancelAndJoin()
        assertEquals(baseline, app.registeredReceivers.size)
        clock.current = Instant.parse("2026-10-22T00:00:00Z")
        broadcast(Intent.ACTION_TIME_TICK)
        runCurrent()
        assertEquals(1, seen.size)
        val resumed = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { updates.collect { seen += it } }
        runCurrent()
        assertEquals(LocalDateTime.parse("2026-10-22T08:00:00"), seen.last())
        resumed.cancelAndJoin()
        assertEquals(baseline, app.registeredReceivers.size)
    }

    private fun broadcast(action: String) {
        context.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }
}
