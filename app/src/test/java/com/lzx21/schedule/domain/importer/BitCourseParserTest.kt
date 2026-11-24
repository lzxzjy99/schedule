package com.lzx21.schedule.domain.importer

import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BitCourseParserTest {
    @Test fun `provided BIT format merges one course while retaining week and teacher segments`() {
        val first = courseText(schedule = "2周,星期一,第3节-第4节,良乡校区文萃楼F202")
        val second = courseText(teacher = "教师乙", schedule = "1周,3-16周,星期一,第3节-第4节,良乡校区文萃楼F202")
        val plan = coursePlan("$first\n$second")
        assertEquals(1, plan.courses.size)
        assertEquals("MTH10013", plan.courses.single().code)
        assertEquals("数学分析I（拔尖班）", plan.courses.single().name)
        assertEquals("01", plan.courses.single().classNumber)
        assertEquals(2, plan.meetings.size)
        assertEquals(setOf(2), plan.meetings.first().weeks)
        assertEquals(setOf(1) + (3..16), plan.meetings.last().weeks)
        assertEquals("教师乙", plan.meetings.last().teacher)
        assertEquals("良乡校区文萃楼F202", plan.meetings.last().location)
        assertTrue(plan.conflicts.isEmpty())
        assertTrue(plan.unresolved.isEmpty())
        assertTrue(plan.isValidForSave())
    }

    @Test fun `repeated cells produce stable identifiers and no duplicate schedules`() {
        val text = courseText()
        val first = coursePlan(text, text)
        val second = coursePlan(text)
        assertEquals(second.courses, first.courses)
        assertEquals(second.meetings, first.meetings)
        assertEquals(64, first.meetings.single().id.length)
    }

    @Test fun `explicit weekday and periods override cell position`() {
        val plan = coursePlan("下午", "", courseText(schedule = "1-16周,星期日,第12节-第13节,文萃楼A101"))
        assertEquals(7, plan.meetings.single().weekday)
        assertEquals(12, plan.meetings.single().firstPeriod)
        assertEquals(13, plan.meetings.single().lastPeriod)
        assertTrue(plan.unresolved.isEmpty())
    }

    @Test fun `location and duration changes across weeks remain separate`() {
        val plan = coursePlan(courseText(schedule = "1-8周,星期一,第3节-第5节,A101") + "\n" +
            courseText(schedule = "9-16周,星期一,第3节-第4节,B202"))
        assertEquals(1, plan.courses.size)
        assertEquals(listOf(5, 4), plan.meetings.map { it.lastPeriod })
        assertEquals(listOf("A101", "B202"), plan.meetings.map { it.location })
        assertTrue(plan.conflicts.isEmpty())
    }

    @Test fun `same title with different codes or teaching classes does not merge`() {
        val plan = coursePlan(courseText(), courseText(code = "MTH10014"), courseText(classNumber = "02"))
        assertEquals(3, plan.courses.size)
        assertEquals(3, plan.meetings.size)
    }

    @Test fun `multiple schedule lines keep common course and teacher`() {
        val plan = coursePlan(courseText() + "\n2-16周(双),星期三,第6节-第7节,理教B101")
        assertEquals(1, plan.courses.size)
        assertEquals(2, plan.meetings.size)
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14, 16), plan.meetings.last().weeks)
    }

    @Test fun `invalid weeks periods and absent room remain review notes`() {
        val cases = mapOf(
            "-1周,星期一,第3节-第4节,A101" to CourseParseIssue.INVALID_WEEKS,
            "1周,星期一,第4节-第3节,A101" to CourseParseIssue.INVALID_PERIODS,
            "1周,星期一,第3节-第99999999999999999节,A101" to CourseParseIssue.INVALID_PERIODS,
            "1周,星期一,第3节-第14节,A101" to CourseParseIssue.INVALID_PERIODS,
            "1周,星期一,第3节-第4节" to CourseParseIssue.MISSING_LOCATION,
        )
        cases.forEach { (schedule, issue) ->
            val plan = coursePlan(courseText(schedule = schedule))
            assertEquals(schedule, issue, plan.unresolved.single().issue)
            assertTrue(plan.unresolved.single().text.contains(schedule))
            assertTrue(plan.meetings.isEmpty())
            assertEquals(1, plan.courses.size)
            assertFalse(plan.isValidForSave())
        }
    }

    @Test fun `unknown format is retained rather than guessed from grid coordinates`() {
        val plan = coursePlan("数学分析\n教师甲\n某个时间在某个教室", courseText())
        assertEquals(1, plan.meetings.size)
        assertEquals(1, plan.unresolved.size)
        assertTrue(plan.unresolved.single().text.startsWith("数学分析"))
    }

    @Test fun `conflicts require common week day and overlapping periods`() {
        val plan = coursePlan(courseText(), courseText(code = "PHY10001", name = "物理", schedule = "8周,星期一,第4节-第5节,C101"))
        assertEquals(1, plan.conflicts.size)
        val separate = coursePlan(courseText(), courseText(code = "PHY10001", schedule = "8周,星期一,第5节-第6节,C101"))
        assertTrue(separate.conflicts.isEmpty())
    }

    @Test fun `header only table cannot replace saved timetable with empty results`() {
        val plan = coursePlan("3", "", "")
        assertTrue(plan.courses.isEmpty())
        assertTrue(plan.unresolved.isEmpty())
        assertFalse(plan.isValidForSave())
    }
}
