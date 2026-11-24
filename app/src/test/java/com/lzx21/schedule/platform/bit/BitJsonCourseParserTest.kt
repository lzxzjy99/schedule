package com.lzx21.schedule.platform.bit

import com.lzx21.schedule.domain.importer.SnapshotValidation
import com.lzx21.schedule.domain.importer.SnapshotValidator
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import org.junit.Assert.*
import org.junit.Test

class BitJsonCourseParserTest {
    @Test fun `parses structured teaching center schedule including unscheduled rows`() {
        val json = """
            {
              "code": "0",
              "datas": {
                "cxxszhxqkb": {
                  "rows": [
                    {
                      "XNXQDM": "2026-2027-1",
                      "KCH": "MTH10013",
                      "KCM": "数学分析I",
                      "KXH": "01",
                      "SKJS": "张老师",
                      "JASMC": "良乡校区文萃楼F202",
                      "SKZC": "11110000",
                      "SKXQ": 1,
                      "KSJC": 3,
                      "JSJC": 4
                    },
                    {
                      "XNXQDM": "2026-2027-1",
                      "KCH": "MTH10013",
                      "KCM": "数学分析I",
                      "KXH": "01",
                      "SKJS": "张老师",
                      "JASMC": "良乡校区文萃楼F202",
                      "SKZC": "01010000",
                      "SKXQ": 3,
                      "KSJC": 1,
                      "JSJC": 2
                    },
                    {
                      "XNXQDM": "2026-2027-1",
                      "KCH": "PE10001",
                      "KCM": "体育实践",
                      "KXH": "02",
                      "SKJS": "李老师",
                      "JASMC": "",
                      "SKZC": "0000",
                      "SKXQ": 0,
                      "KSJC": 0,
                      "JSJC": 0
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val parsed = BitJsonCourseParser.parse(json, BitAcademicCalendar.semester, "2026-2027-1")
        assertEquals(listOf("2026-2027-1"), parsed.semesterLabels)
        assertEquals(2, parsed.plan.courses.size)
        assertEquals(2, parsed.plan.meetings.size)
        assertTrue(parsed.plan.unresolved.isEmpty())
        assertTrue(parsed.plan.isValidForSave())
        assertTrue(SnapshotValidator.validate(parsed.plan.snapshot.rows) is SnapshotValidation.Accepted)

        val monday = parsed.plan.meetings.first { it.weekday == 1 }
        assertEquals(setOf(1, 2, 3, 4), monday.weeks)
        assertEquals(3, monday.firstPeriod)
        assertEquals(4, monday.lastPeriod)
        assertEquals("良乡校区文萃楼F202", monday.location)

        val wednesday = parsed.plan.meetings.first { it.weekday == 3 }
        assertEquals(setOf(2, 4), wednesday.weeks)
    }

    @Test fun `rejects malformed schedule row with out of range period`() {
        val bad = """
            {
              "code": "0",
              "datas": {
                "cxxszhxqkb": {
                  "rows": [
                    {
                      "XNXQDM": "2026-2027-1",
                      "KCH": "BAD01",
                      "KCM": "坏数据",
                      "SKZC": "1",
                      "SKXQ": 1,
                      "KSJC": 1,
                      "JSJC": 99
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        assertThrows(BitSyncException::class.java) {
            BitJsonCourseParser.parse(bad, BitAcademicCalendar.semester, "2026-2027-1")
        }
    }
}
