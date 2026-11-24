package com.lzx21.schedule.domain.time

class BitSchoolConfigProvider : SchoolConfigProvider {
    override val calendar: AcademicCalendar get() = BitAcademicCalendar
}
