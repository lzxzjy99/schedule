package com.lzx21.schedule.domain.time

class TjuSchoolConfigProvider : SchoolConfigProvider {
    override val calendar: AcademicCalendar get() = TjuAcademicCalendar
}
