package com.lzx21.schedule.domain.time

import java.util.ServiceLoader

interface SchoolConfigProvider { val calendar: AcademicCalendar }

object SchoolEnvironment {
    @Volatile private var configured: AcademicCalendar? = null
    fun configure(calendar: AcademicCalendar) { configured = calendar }
    val calendar: AcademicCalendar get() = configured ?: discovered
    private val discovered: AcademicCalendar by lazy {
        ServiceLoader.load(SchoolConfigProvider::class.java, SchoolConfigProvider::class.java.classLoader)
            .firstOrNull()?.calendar ?: error("No SchoolConfigProvider registered")
    }
}
