package com.lzx21.schedule.data

import com.lzx21.schedule.domain.model.Course
import com.lzx21.schedule.domain.model.MeetingRule
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.model.Semester
import com.lzx21.schedule.domain.time.SchoolEnvironment
import org.json.JSONArray

/** Caller holds the Room transaction so that courses and import revision belong to one snapshot. */
internal suspend fun TimetableDao.readSchoolTimetable(selected: Semester): SavedTimetable? {
    val source = SchoolEnvironment.calendar.SOURCE_ID
    val semester = selected.id
    val batch = batch(source, semester) ?: return null
    val notes = JSONArray(batch.unresolvedText)
    return SavedTimetable(
        selected,
        courses(source, semester).map { Course(it.id, it.code, it.name, it.classNumber) },
        meetings(source, semester).map { MeetingRule(it.id, it.courseId, it.teacher, it.weekday,
            it.firstPeriod, it.lastPeriod, it.weeks.split(',').map(String::toInt).toSet(), it.location) },
        batch.revision, List(notes.length()) { notes.getJSONObject(it).getString("text") },
    )
}
