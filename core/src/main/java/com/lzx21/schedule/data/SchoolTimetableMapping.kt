package com.lzx21.schedule.data

import com.lzx21.schedule.domain.model.Course
import com.lzx21.schedule.domain.model.MeetingRule
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.model.Semester
import com.lzx21.schedule.domain.time.SchoolEnvironment
import java.time.LocalDate
import org.json.JSONArray

/** Caller holds the Room transaction so that courses and import revision belong to one snapshot. */
internal suspend fun TimetableDao.readSchoolTimetable(selected: Semester): SavedTimetable? {
    val source = SchoolEnvironment.calendar.SOURCE_ID
    val batch = batch(source, selected.id) ?: return null
    return readBatchTimetable(source, selected, batch)
}

internal suspend fun TimetableDao.readAllSchoolTimetables(selected: Semester): List<SavedTimetable> {
    val source = SchoolEnvironment.calendar.SOURCE_ID
    return batches(source).mapNotNull { batch ->
        val semester = if (batch.semesterId == selected.id) {
            selected
        } else {
            val monday = runCatching { LocalDate.parse(batch.weekOneMonday) }.getOrNull() ?: return@mapNotNull null
            Semester(batch.semesterId, batch.semesterName, monday)
        }
        readBatchTimetable(source, semester, batch)
    }
}

private suspend fun TimetableDao.readBatchTimetable(source: String, semester: Semester, batch: ImportBatchEntity): SavedTimetable {
    val notes = JSONArray(batch.unresolvedText)
    return SavedTimetable(
        semester,
        courses(source, semester.id).map { Course(it.id, it.code, it.name, it.classNumber) },
        meetings(source, semester.id).map { MeetingRule(it.id, it.courseId, it.teacher, it.weekday,
            it.firstPeriod, it.lastPeriod, it.weeks.split(',').map(String::toInt).toSet(), it.location) },
        batch.revision, List(notes.length()) { notes.getJSONObject(it).getString("text") },
    )
}
