package com.lzx21.schedule.domain.time

import java.time.LocalDate

/** Times verified against the maintained WePeiYang client. Term anchor is provisional (recording week 12). */
object TjuAcademicCalendar : AcademicCalendar("tju", "tju-undergraduate", LocalDate.of(2026, 8, 31),
    listOf("08:30" to "09:15", "09:20" to "10:05", "10:25" to "11:10", "11:15" to "12:00",
        "13:30" to "14:15", "14:20" to "15:05", "15:25" to "16:10", "16:15" to "17:00",
        "18:30" to "19:15", "19:20" to "20:05", "20:10" to "20:55", "21:00" to "21:45"),
    listOf("07:30" to "08:00", "08:00" to "08:30"),
    listOf("22:00" to "22:30", "22:30" to "23:00"))
