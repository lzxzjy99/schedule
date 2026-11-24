package com.lzx21.schedule.domain.importer

import com.lzx21.schedule.domain.model.AppSettings

/** Only an unambiguous visible academic-year/term label can authorize unattended changes. */
object SemesterLabels {
    private val label = Regex("(20\\d{2})\\s*[-—－–]\\s*(20\\d{2})\\s*(?:学年)?\\s*(?:第?\\s*([一二12])\\s*学期|[-—－]\\s*([12]))")
    fun matches(labels: List<String>, settings: AppSettings): Boolean =
        extract(labels) == setOf(settings.academicYear to settings.term)

    fun extract(labels: List<String>): Set<Pair<Int, Int>>? {
        if (labels.size > 40 || labels.any { it.length > 160 }) return null
        return labels.flatMap { text -> label.findAll(text).mapNotNull { match ->
            val year = match.groupValues[1].toInt()
            if (match.groupValues[2].toInt() != year + 1) null else {
                val term = (match.groupValues[3].ifEmpty { match.groupValues[4] }).let { if (it in setOf("1", "一")) 1 else 2 }
                year to term
            }
        }.toList() }.toSet()
    }
}
