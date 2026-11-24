package com.lzx21.schedule

import com.lzx21.schedule.domain.importer.BitCourseParser
import com.lzx21.schedule.domain.importer.TimetableSnapshot

fun courseText(
    code: String = "MTH10013", name: String = "数学分析I（拔尖班）", teacher: String = "教师甲",
    schedule: String = "1-16周,星期一,第3节-第4节,良乡校区文萃楼F202", classNumber: String = "01",
) = "本$code\u00a0$name[$classNumber]\n$teacher\n$schedule"

fun courseSnapshot(vararg cells: String) = TimetableSnapshot(listOf(
    listOf("节次", "周一", "周二", "周三", "周四", "周五", "周六", "周日"), cells.toList(),
))

fun coursePlan(vararg cells: String) = BitCourseParser.parse(courseSnapshot(*cells))
