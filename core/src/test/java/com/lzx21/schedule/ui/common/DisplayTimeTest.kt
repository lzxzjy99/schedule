package com.lzx21.schedule.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class DisplayTimeTest {
    @Test fun `same day range avoids a redundant date and pads clock digits`() {
        val start = LocalDateTime.parse("2026-10-21T08:00")
        assertEquals("10月21日 08:00—09:05", DisplayTime.range(start, start.plusMinutes(65)))
    }
    @Test fun `overnight range and end clearly identify the following day`() {
        val start = LocalDateTime.parse("2026-10-21T23:50")
        assertEquals("次日 10月22日 00:35", DisplayTime.end(start, start.plusMinutes(45)))
        assertEquals("10月21日 23:50—次日 10月22日 00:35", DisplayTime.range(start, start.plusMinutes(45)))
    }
    @Test fun `year boundary includes both years rather than hiding the actual dates`() {
        val start = LocalDateTime.parse("2026-12-31T23:50")
        assertEquals("2026年12月31日 23:50—次日 2027年1月1日 00:35", DisplayTime.range(start, start.plusMinutes(45)))
    }
}
