package com.lzx21.schedule.domain.importer

import org.junit.Assert.assertEquals
import org.junit.Test

class WeekPatternParserTest {
    @Test fun `single week and segmented ranges preserve all weeks`() {
        assertEquals(setOf(1) + (3..16), weeks("1周,3-16周"))
        assertEquals(setOf(2), weeks("2周"))
    }

    @Test fun `odd and even weeks apply to their own segment`() {
        assertEquals((2..16 step 2).toSet(), weeks("2-16周(双)"))
        assertEquals(setOf(1, 3, 5, 8, 10), weeks("1-5周(单),8-10周(双)"))
    }

    @Test fun `fullwidth punctuation and spacing normalize without changing meaning`() {
        assertEquals(setOf(2, 4, 6, 9), weeks(" 2～6周（双），9周 "))
    }

    @Test fun `duplicates are removed without changing week parity`() {
        assertEquals((1..4).toSet(), weeks("1-3周,2-4周,1周"))
    }

    @Test fun `negative zero reversed malformed and overflow weeks are rejected`() {
        listOf("", "-1周", "0周", "5-2周", "1-61周", "第八周", "1周,", ",1周", "1周,,2周",
            "1周2周", "1-999999999999999999999周", "9999999999999999周", "2周(单)", "1-3周(单双)").forEach {
            assertEquals(it, WeekPatternResult.Invalid, WeekPatternParser.parse(it))
        }
    }

    @Test fun `supported bound and formatted ranges round trip`() {
        assertEquals(setOf(60), weeks("60周"))
        val values = setOf(1, 3, 4, 5, 8, 12, 13)
        assertEquals(values, weeks(WeekPatternParser.format(values)))
    }

    private fun weeks(text: String) = (WeekPatternParser.parse(text) as WeekPatternResult.Accepted).weeks
}
