package com.lzx21.schedule.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.lzx21.schedule.R
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import com.lzx21.schedule.ui.theme.ScheduleTheme
import java.io.File
import java.time.LocalDate
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeVisualPreviewTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>
    @Before fun setup() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java)
        controller.get().setTheme(R.style.Theme_LightTimetable)
        controller.setup().visible()
    }
    @After fun cleanup() { compose.runOnUiThread { controller.pause().stop().destroy() } }

    @Test fun `dual brand home preserves full week and accessible actions in light and dark previews`() {
        val dark = mutableStateOf(false)
        val plan = coursePlan(
            courseText(code = "MTH10013", name = "数学分析", schedule = "1-16周,星期一,第3节-第4节,良乡校区文萃楼F202"),
            courseText(code = "MTH10012", name = "高等代数", schedule = "1-16周,星期一,第7节-第8节,良乡校区文萃楼A102"),
            courseText(code = "ENG10001", name = "大学英语", schedule = "1-16周,星期二,第1节-第2节,良乡校区文萃楼B203"),
            courseText(code = "CS10001", name = "程序设计", schedule = "1-16周,星期二,第5节-第6节,良乡校区文萃楼D101"),
            courseText(code = "MTH10013", name = "数学分析", schedule = "1-16周,星期三,第3节-第4节,良乡校区文萃楼F202"),
            courseText(code = "PHY10001", name = "大学物理", schedule = "1-16周,星期四,第3节-第4节,良乡校区文萃楼E201"),
            courseText(code = "MTH10012", name = "高等代数", schedule = "1-16周,星期四,第7节-第8节,良乡校区文萃楼A102"),
            courseText(code = "PE10001", name = "体育", schedule = "1-16周,星期五,第5节-第6节,良乡校区体育馆")
        )
        val config = AppSettings()
        val monday = LocalDate.of(2026, 11, 2)
        val saved = SavedTimetable(config.semester, plan.courses, plan.meetings, 1)
        val events = listOf(
            PersonalEvent("morning", "晨读", "图书馆", monday.atTime(7, 0), 30, 1),
            PersonalEvent("meeting", "开会", "会议室", monday.plusDays(2).atTime(18, 30), 45, 1),
            PersonalEvent("homework", "写作业", "图书馆", monday.plusDays(1).atTime(21, 15), 45, 1),
            PersonalEvent("weekend", "阅读", "", monday.plusDays(6).atTime(22, 10), 40, 1)
        )
        var syncs = 0
        var settings = 0
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme(darkTheme = dark.value) {
            ScheduleHomeScreen(TimetableUiState(loading = false, saved = saved, week = 7,
                occurrences = BitAcademicCalendar.occurrences(saved, 7), events = events, eventsLoading = false),
                onPreviousWeek = {}, onNextWeek = {}, onCurrentWeek = {}, onRetry = {},
                onImportClick = { syncs++ }, onSettings = { settings++ }, onCreateEvent = { _, _ -> }, onEditEvent = {},
                now = monday.atTime(10, 10))
        } } }
        val out = File("build/design-preview").apply { mkdirs() }
        for (isDark in listOf(false, true)) {
            compose.runOnIdle { dark.value = isDark }
            (1..7).forEach { compose.onNodeWithTag("day-$it").assertIsDisplayed() }
            compose.onNodeWithTag("slot-16").assertIsDisplayed()
            compose.onNodeWithText("顷刻 · 日程").assertIsDisplayed()
            compose.onNodeWithTag("current-time-block").assertIsDisplayed()
            compose.onNodeWithContentDescription("同步课表").performClick()
            compose.onNodeWithContentDescription("设置").performClick()
            compose.waitForIdle()
            compose.runOnUiThread {
                val content = controller.get().findViewById<ViewGroup>(android.R.id.content)
                val bitmap = Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888)
                content.draw(Canvas(bitmap))
                File(out, if (isDark) "home-dark.png" else "home-light.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
        assertEquals(2, syncs)
        assertEquals(2, settings)
    }
}
