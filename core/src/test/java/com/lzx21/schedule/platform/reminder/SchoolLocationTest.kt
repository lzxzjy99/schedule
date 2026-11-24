package com.lzx21.schedule.platform.reminder

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.reminder.EventReminder
import com.lzx21.schedule.domain.time.AcademicCalendar
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.ui.home.CourseDisplay
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SchoolLocationTest {
    private val bit = SchoolEnvironment.calendar
    private val tju = AcademicCalendar("tju", "tju-undergraduate", bit.defaultWeekOneMonday,
        emptyList(), emptyList(), emptyList())

    @Test fun `location prefix follows explicit school configuration in cards and reminders`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val event = PersonalEvent("location", "自习", "良乡校区图书馆", LocalDateTime.parse("2026-10-19T08:00"), 30)
        val reminder = EventReminder(event, event.start.atZone(bit.zone).toInstant())
        assertEquals("图书馆", CourseDisplay.compactLocation(event.location, bit))
        assertEquals(event.location, CourseDisplay.compactLocation(event.location, tju))
        assertTrue(RingingNotification.text(context, listOf(reminder), bit).endsWith(" 图书馆"))
        assertTrue(RingingNotification.text(context, listOf(reminder), tju).endsWith(" 良乡校区图书馆"))
        val embedded = event.copy(location = "教室旁良乡校区地图")
        val embeddedReminder = EventReminder(embedded, reminder.trigger)
        assertTrue(RingingNotification.text(context, listOf(embeddedReminder), bit).endsWith(" 教室旁良乡校区地图"))
    }
}
