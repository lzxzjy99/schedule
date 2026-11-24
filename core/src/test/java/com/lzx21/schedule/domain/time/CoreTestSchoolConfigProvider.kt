package com.lzx21.schedule.domain.time

import java.time.LocalDate

/** Standalone 13-period fixture for shared tests. */
private object CoreTestAcademicCalendar : AcademicCalendar("bit", "bit-undergraduate", LocalDate.of(2026, 9, 21),
    listOf("08:00" to "08:45", "08:50" to "09:35", "09:55" to "10:40",
        "10:45" to "11:30", "11:35" to "12:20", "13:20" to "14:05",
        "14:10" to "14:55", "15:15" to "16:00", "16:05" to "16:50",
        "16:55" to "17:40", "18:30" to "19:15", "19:20" to "20:05", "20:10" to "20:55"),
    listOf("07:00" to "07:30", "07:30" to "08:00"),
    listOf("21:15" to "22:00", "22:15" to "23:00"), campusLocationPrefix = "良乡校区")

class CoreTestSchoolConfigProvider : SchoolConfigProvider {
    override val calendar: AcademicCalendar get() = CoreTestAcademicCalendar
}
