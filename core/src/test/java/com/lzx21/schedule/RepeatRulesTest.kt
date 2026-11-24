package com.lzx21.schedule

import com.lzx21.schedule.domain.model.EventRepeat
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.RepeatFrequency
import com.lzx21.schedule.domain.model.occurrences
import com.lzx21.schedule.domain.time.EventRules
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class RepeatRulesTest {
    @Test fun weekdaysSkipSaturdayAndSundayAndRejectAWeekendStart() {
        val friday = LocalDateTime.of(2026, 11, 20, 18, 0)
        val series = PersonalEvent("series", "学习", "", friday, 30, repeat = EventRepeat(RepeatFrequency.WEEKDAYS, 3))
        assertEquals(listOf(friday, friday.plusDays(3), friday.plusDays(4)), series.occurrences().map { it.start })
        assertFalse(EventRules.isValid(series.copy(start = friday.plusDays(1))))
        assertTrue(EventRules.isValid(series))
    }
}
