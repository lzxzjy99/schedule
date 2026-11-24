package com.lzx21.schedule.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.ui.theme.ScheduleTheme
import androidx.compose.runtime.mutableStateOf
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomePresentationTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var activity: ActivityController<ComponentActivity>
    @Before fun setup() { activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible() }
    @After fun cleanup() { compose.runOnUiThread { activity.pause().stop().destroy() } }

    @Test fun `home light renders complete week and utility actions work`() = present(false)
    @Test fun `home dark renders complete week`() = present(true)

    @Test fun `sync stage is shown cancellation works and failure offers the school page`() {
        val stage = mutableStateOf<String?>("正在登录学校…")
        var cancelled = false
        var manual = false
        compose.runOnUiThread { activity.get().setContent { ScheduleTheme {
            ScheduleHomeScreen(TimetableUiState(loading = false, eventsLoading = false),
                onPreviousWeek = {}, onNextWeek = {}, onCurrentWeek = {}, onRetry = {}, onImportClick = {},
                onCreateEvent = { _, _ -> }, onEditEvent = {}, syncMessage = stage.value,
                updateMessage = "同步未完成", onCancelSync = { cancelled = true; stage.value = null },
                onManualSync = { manual = true })
        } } }
        compose.onNodeWithText("正在登录学校…").assertIsDisplayed()
        compose.onNodeWithContentDescription("同步课表").assertIsNotEnabled()
        compose.onNodeWithText("取消同步").performClick()
        assertTrue(cancelled)
        compose.onNodeWithText("正在登录学校…").assertDoesNotExist()
        compose.onNodeWithContentDescription("同步课表").assertIsEnabled()
        compose.onNodeWithText("打开校方页面处理").performClick()
        assertTrue(manual)
    }

    @Test fun `hidden interval events are surfaced and selected course tracks timetable updates`() {
        val monday = LocalDate.of(2026, 11, 9)
        val course = Course("demo-0", "DEMO0", "高等代数", "01")
        val rule = MeetingRule("rule-0", course.id, "张老师", 1, 3, 4, setOf(8), "教室A")
        val updatedRule = rule.copy(teacher = "李老师", location = "教室B")
        val occurrence = CourseOccurrence(course, rule, monday.atTime(9, 55), monday.atTime(11, 35))
        val updatedOccurrence = occurrence.copy(rule = updatedRule)
        val hidden = PersonalEvent("hidden", "凌晨同步", "", monday.atTime(3, 0), 30, 1)
        val state = mutableStateOf(
            TimetableUiState(
                loading = false,
                eventsLoading = false,
                week = 8,
                saved = SavedTimetable(AppSettings().semester, listOf(course), listOf(rule), 1),
                occurrences = listOf(occurrence),
                events = listOf(hidden),
            ),
        )
        compose.runOnUiThread {
            activity.get().setContent {
                ScheduleTheme {
                    ScheduleHomeScreen(
                        state = state.value,
                        onPreviousWeek = {},
                        onNextWeek = {},
                        onCurrentWeek = {},
                        onRetry = {},
                        onImportClick = {},
                        onCreateEvent = { _, _ -> },
                        onEditEvent = {},
                    )
                }
            }
        }
        compose.onNodeWithText("本周另有 1 个时段外日程，点击查看").assertIsDisplayed()
        compose.onNodeWithText("高等代数").performClick()
        compose.onNodeWithText("张老师", substring = true).assertIsDisplayed()
        compose.runOnUiThread {
            state.value = state.value.copy(
                saved = SavedTimetable(AppSettings().semester, listOf(course), listOf(updatedRule), 2),
                occurrences = listOf(updatedOccurrence),
            )
        }
        compose.onNodeWithText("李老师", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi")
    fun `small screen with larger fonts retains navigation and full timetable`() = present(false, 1.3f, "small")

    private fun present(dark: Boolean, fontScale: Float = 1f, name: String = if (dark) "dark" else "light") {
        val monday = LocalDate.of(2026, 11, 9)
        val courses = listOf("数学分析Ⅰ", "线性代数", "大学英语", "程序设计", "普通物理", "体育", "大学生心理健康")
            .mapIndexed { i, title -> Course("demo-$i", "DEMO$i", title, "01") }
        val rules = listOf(Triple(1, 3, 4), Triple(2, 1, 2), Triple(3, 3, 4), Triple(4, 1, 2),
            Triple(5, 3, 4), Triple(2, 8, 9), Triple(4, 6, 7)).mapIndexed { i, (day, first, last) ->
            MeetingRule("rule-$i", courses[i].id, "示例教师", day, first, last, setOf(8), "良乡校区文萃楼F20${i + 1}") }
        val saved = SavedTimetable(AppSettings().semester, courses, rules, 1)
        val events = listOf(PersonalEvent("homework", "写作业", "图书馆", monday.atTime(15, 15), 90, 1),
            PersonalEvent("meeting", "小组讨论", "线上", monday.plusDays(2).atTime(19, 20), 45, 1),
            PersonalEvent("night", "阅读", "", monday.plusDays(4).atTime(21, 15), 45, 1))
        var synced = false
        var settings = false
        var previous = false
        var next = false
        compose.runOnUiThread { activity.get().setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                ScheduleTheme(darkTheme = dark) {
                    ScheduleHomeScreen(TimetableUiState(loading = false, saved = saved, week = 8,
                        occurrences = SchoolEnvironment.calendar.occurrences(saved, 8), events = events, eventsLoading = false),
                        onPreviousWeek = { previous = true }, onNextWeek = { next = true }, onCurrentWeek = {}, onRetry = {},
                        onImportClick = { synced = true }, onCreateEvent = { _, _ -> }, onEditEvent = {},
                        onSettings = { settings = true }, now = monday.atTime(10, 5))
                }
            }
        } }
        compose.waitForIdle()
        compose.onNodeWithText("第 8 周").assertIsDisplayed()
        compose.onNodeWithText("本周").assertDoesNotExist()
        (1..7).forEach { compose.onNodeWithTag("day-$it").assertIsDisplayed() }
        (0 until 17).forEach { compose.onNodeWithTag("slot-$it").assertIsDisplayed() }
        compose.onNodeWithTag("current-time-block").assertIsDisplayed()
        compose.onAllNodes(hasScrollAction()).assertCountEquals(0)
        compose.onNodeWithContentDescription("同步课表").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("设置").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("上一周").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("下一周").assertIsDisplayed().performClick()
        assertTrue(synced && settings && previous && next)
        val output = File("build/ui-preview/1.3.0").apply { mkdirs() }
        compose.runOnUiThread {
            val root = activity.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(output, "home-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
