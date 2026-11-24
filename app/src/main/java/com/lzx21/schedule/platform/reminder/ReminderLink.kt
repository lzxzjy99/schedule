package com.lzx21.schedule.platform.reminder

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lzx21.schedule.MainActivity
import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.reminder.CourseReminder
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import java.time.Instant

data class ReminderLink(val ruleId: String, val startMillis: Long) {
    fun resolve(saved: SavedTimetable): CourseOccurrence? = runCatching {
        val local = Instant.ofEpochMilli(startMillis).atZone(BitAcademicCalendar.zone).toLocalDateTime()
        val week = BitAcademicCalendar.weekOf(local.toLocalDate(), saved.semester)
        if (week !in 1..BitAcademicCalendar.MAX_SUPPORTED_WEEK) null
        else BitAcademicCalendar.occurrences(saved, week).find { it.rule.id == ruleId && it.start == local }
    }.getOrNull()

    companion object {
        fun intent(context: Context, reminder: CourseReminder): Intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW).setData(Uri.Builder().scheme("lighttimetable").authority("course")
                .appendPath(reminder.occurrence.rule.id).appendQueryParameter("start", reminder.start.toEpochMilli().toString()).build())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun parse(intent: Intent): ReminderLink? {
            val uri = intent.data ?: return null
            if (intent.action != Intent.ACTION_VIEW || uri.scheme != "lighttimetable" || uri.host != "course") return null
            val rule = uri.pathSegments.singleOrNull()?.takeIf { it.isNotBlank() && it.length <= 256 } ?: return null
            return uri.getQueryParameter("start")?.toLongOrNull()?.let { ReminderLink(rule, it) }
        }
    }
}
