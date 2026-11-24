package com.lzx21.schedule

import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class MutableClock(var current: Instant, private val zone: ZoneId = SchoolEnvironment.calendar.zone) : Clock() {
    override fun instant() = current
    override fun getZone() = zone
    override fun withZone(zone: ZoneId): Clock = object : Clock() {
        override fun instant() = this@MutableClock.instant()
        override fun getZone() = zone
        override fun withZone(zone: ZoneId) = this@MutableClock.withZone(zone)
    }
}
