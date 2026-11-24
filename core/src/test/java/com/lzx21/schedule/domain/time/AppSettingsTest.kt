package com.lzx21.schedule.domain.time

import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.SettingsIssue
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AppSettingsTest {
    @Test fun `validation reports the first relevant field without accepting formerly invalid settings`() {
        val invalid = listOf(
            AppSettings(academicYear = Int.MAX_VALUE) to SettingsIssue.YEAR,
            AppSettings(term = 3) to SettingsIssue.TERM,
            AppSettings(weekOneMonday = LocalDate.of(2026, 9, 22)) to SettingsIssue.START,
            AppSettings(eventPresets = List(13) { "$it" }) to SettingsIssue.PRESET_COUNT,
            AppSettings(eventPresets = listOf("字".repeat(21))) to SettingsIssue.PRESET_LENGTH,
            AppSettings(eventPresets = listOf("重复", "重复"), refreshMinutes = 4) to SettingsIssue.PRESET_DUPLICATE,
            AppSettings(refreshMinutes = 4, reminderMinutes = 0) to SettingsIssue.INTERVAL,
            AppSettings(reminderMinutes = 0) to SettingsIssue.REMINDER,
            AppSettings(eventReminderMinutes = -1) to SettingsIssue.EVENT_REMINDER,
            AppSettings(revision = Long.MAX_VALUE) to SettingsIssue.REVISION,
        )
        invalid.forEach { (config, issue) -> assertEquals(issue, config.validationIssue()); assertFalse(config.isValid()) }
        assertNull(AppSettings().validationIssue())
    }
    @Test fun `default corrected anchor makes October 19 to 25 week five`() {
        val config = AppSettings()
        assertTrue(config.isValid())
        assertEquals(30, config.reminderMinutes)
        assertTrue(config.remindersEnabled)
        assertEquals(10, config.eventReminderMinutes)
        assertTrue(config.eventRemindersEnabled)
        assertEquals(LocalDate.of(2026, 9, 21), config.semester.weekOneMonday)
        assertEquals(5, SchoolEnvironment.calendar.weekOf(LocalDate.of(2026, 10, 19), config.semester))
        assertEquals(5, SchoolEnvironment.calendar.weekOf(LocalDate.of(2026, 10, 25), config.semester))
        assertEquals(6, SchoolEnvironment.calendar.weekOf(LocalDate.of(2026, 10, 26), config.semester))
    }
    @Test fun `term identity is independent from adjustable anchor`() {
        val first = AppSettings()
        assertEquals(first.semester.id, first.copy(weekOneMonday = first.weekOneMonday.plusWeeks(1)).semester.id)
        assertNotEquals(first.semester.id, first.copy(term = 2).semester.id)
        assertNotEquals(first.semester.id, first.copy(academicYear = 2027).semester.id)
    }
    @Test fun `presets and periodic intervals have explicit validation limits`() {
        assertTrue(AppSettings(eventPresets = emptyList(), refreshMinutes = 15).isValid())
        assertTrue(AppSettings(refreshMinutes = 43200).isValid())
        listOf(AppSettings(refreshMinutes = 1), AppSettings(refreshMinutes = -1), AppSettings(refreshMinutes = 43201),
            AppSettings(eventPresets = listOf("重复", "重复")), AppSettings(eventPresets = listOf(" x")),
            AppSettings(eventPresets = listOf("字".repeat(21))), AppSettings(term = 3),
            AppSettings(weekOneMonday = LocalDate.of(2026, 9, 22)), AppSettings(reminderMinutes = 0),
            AppSettings(reminderMinutes = 1441), AppSettings(eventReminderMinutes = 1441)).forEach { assertFalse(it.isValid()) }
        assertTrue(AppSettings(eventReminderMinutes = 0).isValid())
    }
}
