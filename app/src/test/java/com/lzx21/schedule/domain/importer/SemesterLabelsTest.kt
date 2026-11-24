package com.lzx21.schedule.domain.importer

import com.lzx21.schedule.domain.model.AppSettings
import org.junit.Assert.*
import org.junit.Test

class SemesterLabelsTest {
    @Test fun `recognized academic year and term formats agree with active settings`() {
        listOf("2026-2027-1", "2026—2027学年第一学期", "2026-2027 1学期").forEach {
            assertTrue(SemesterLabels.matches(listOf(it), AppSettings()))
        }
        assertTrue(SemesterLabels.matches(listOf("2026-2027-2"), AppSettings(term = 2)))
    }
    @Test fun `unknown conflicting or wrong terms require review`() {
        listOf(emptyList(), listOf("我的课表"), listOf("2026-2028-1"), listOf("2025-2026-1"),
            listOf("2026-2027-1", "2026-2027-2")).forEach { assertFalse(SemesterLabels.matches(it, AppSettings())) }
    }
}
