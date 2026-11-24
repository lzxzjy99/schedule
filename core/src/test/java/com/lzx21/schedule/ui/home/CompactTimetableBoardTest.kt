package com.lzx21.schedule.ui.home

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import android.content.Intent
import com.lzx21.schedule.MutableClock
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.CourseOccurrence
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.ui.theme.ScheduleTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.format.DateTimeFormatter
import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompactTimetableBoardTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>

    @Before fun setup() { controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible() }
    @After fun cleanup() { compose.runOnUiThread { controller.pause().stop().destroy() } }

    @Test fun `small phone fits all days periods and clock endpoints`() = checkBoard(320, 480)
    @Test fun `regular phone separates end and start times around the line and retains course details access`() = checkBoard(360, 600)
    @Test fun `tall phone with larger text keeps the entire week inside its bounds`() = checkBoard(411, 740, 1.3f)

    @Test
    @Config(qualifiers = "w720dp-h411dp-mdpi")
    fun `landscape keeps all retained rows without scroll`() = checkBoard(640, 280)

    @Test fun `personal events can be created before any school timetable is imported`() {
        var start: LocalTime? = null
        compose.runOnUiThread {
            controller.get().setContent { ScheduleTheme {
                ScheduleHomeScreen(TimetableUiState(loading = false, week = 8, eventsLoading = false),
                    onPreviousWeek = {}, onNextWeek = {}, onCurrentWeek = {}, onRetry = {}, onImportClick = {},
                    onCreateEvent = { _, slot -> start = slot.start }, onEditEvent = {})
            } }
        }
        compose.onNodeWithTag("day-7").assertIsDisplayed()
        compose.onNodeWithTag("empty-0-0").performClick()
        assertEquals(LocalTime.of(7, 0), start)
    }

    @Test fun `highlight follows date time and visible week while preserving event and blank taps`() {
        val monday = LocalDate.of(2026, 10, 19)
        val visible = mutableStateOf(monday)
        val now = mutableStateOf(monday.plusDays(1).atTime(21, 30))
        val event = PersonalEvent("evening", "晚间自习", "图书馆", monday.plusDays(1).atTime(21, 15), 45, 1)
        var eventSelected = false
        var emptyStart: LocalTime? = null
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme(darkTheme = true) {
            Box(Modifier.requiredSize(360.dp, 600.dp)) {
                TimetableBoard(visible.value, emptyList(), {}, events = listOf(event),
                    onEventClick = { eventSelected = true }, onEmptyClick = { _, slot -> emptyStart = slot.start }, now = now.value)
            }
        } } }
        compose.onNodeWithTag("day-2").assertIsSelected()
        compose.onNodeWithTag("current-time-block").assertIsDisplayed()
        assertEquals(bounds("slot-15").top, bounds("current-time-block").top, .1f)
        assertMarkerColor(Color(0xFFB5C7E8))
        compose.onNodeWithTag("event-evening-1").performTouchInput { click() }
        assertTrue(eventSelected)

        compose.runOnIdle { now.value = monday.plusDays(1).atTime(22, 5) }
        compose.onNodeWithTag("current-time-block").assertDoesNotExist()
        compose.onNodeWithTag("current-time-break").assertIsDisplayed()
        assertEquals(bounds("slot-16").top, bounds("current-time-break").center.y, .1f)

        compose.runOnIdle { now.value = monday.plusDays(1).atTime(7, 15) }
        compose.onNodeWithTag("current-time-break").assertDoesNotExist()
        compose.onNodeWithTag("empty-1-0").performTouchInput { click() }
        assertEquals(LocalTime.of(7, 0), emptyStart)

        compose.runOnIdle { now.value = monday.plusDays(2).atStartOfDay() }
        compose.onNodeWithTag("day-2").assertIsNotSelected()
        compose.onNodeWithTag("day-3").assertIsSelected()
        compose.onNodeWithTag("current-time-block").assertDoesNotExist()
        compose.onNodeWithTag("current-time-break").assertDoesNotExist()

        compose.runOnIdle { visible.value = monday.plusWeeks(1) }
        compose.onNodeWithTag("today-column").assertDoesNotExist()
        (1..7).forEach { compose.onNodeWithTag("day-$it").assertIsNotSelected() }
        compose.runOnIdle { visible.value = monday }
        compose.onNodeWithTag("today-column").assertIsDisplayed()
        compose.onNodeWithTag("day-3").assertIsSelected()
    }

    @Test fun `screen clock refreshes on resume and unregisters when paused`() {
        val clock = MutableClock(Instant.parse("2026-10-21T01:54:59Z"))
        val app = org.robolectric.Shadows.shadowOf(controller.get().application)
        val baseline = app.registeredReceivers.size
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme {
            val now by rememberTimetableTime(clock)
            TimetableBoard(LocalDate.of(2026, 10, 19), emptyList(), {}, now = now)
        } } }
        compose.waitForIdle()
        assertEquals(baseline + 1, app.registeredReceivers.size)
        compose.onNodeWithTag("current-time-break").assertIsDisplayed()
        compose.runOnUiThread {
            clock.current = Instant.parse("2026-10-21T01:55:00Z")
            controller.get().sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        }
        compose.waitForIdle()
        compose.onNodeWithTag("current-time-block").assertIsDisplayed()
        assertEquals(bounds("slot-4").top, bounds("current-time-block").top, .1f)
        compose.runOnUiThread { controller.pause() }
        compose.waitForIdle()
        assertEquals(baseline, app.registeredReceivers.size)
        clock.current = Instant.parse("2026-10-22T00:00:00Z")
        compose.runOnUiThread { controller.resume() }
        compose.waitForIdle()
        assertEquals(baseline + 1, app.registeredReceivers.size)
        compose.onNodeWithTag("day-4").assertIsSelected()
        compose.onNodeWithTag("current-time-block").assertIsDisplayed()
        assertEquals(bounds("slot-2").top, bounds("current-time-block").top, .1f)
    }

    @Test fun `notification course replaces existing details once instead of stacking dialogs`() {
        val plan = coursePlan(courseText(), courseText(code = "PHY10001", name = "普通物理", teacher = "教师乙",
            schedule = "5周,星期二,第5节,良乡校区A101"))
        val saved = SavedTimetable(SchoolEnvironment.calendar.semester, plan.courses, plan.meetings, 1)
        val courses = SchoolEnvironment.calendar.occurrences(saved, 5)
        val requested = mutableStateOf<CourseOccurrence?>(null)
        var consumed = 0
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme {
            ScheduleHomeScreen(TimetableUiState(loading = false, week = 5, saved = saved, occurrences = courses, eventsLoading = false),
                onPreviousWeek = {}, onNextWeek = {}, onCurrentWeek = {}, onRetry = {}, onImportClick = {},
                onCreateEvent = { _, _ -> }, onEditEvent = {}, requestedCourse = requested.value,
                onCourseRequestConsumed = { consumed++; requested.value = null })
        } } }
        compose.onNodeWithTag("course-${courses.first().rule.id}").performTouchInput { click() }
        compose.onNodeWithText("教师：教师甲").assertIsDisplayed()
        compose.runOnIdle { requested.value = courses.last() }
        compose.onNodeWithText("教师：教师甲").assertDoesNotExist()
        compose.onNodeWithText("教师：教师乙").assertIsDisplayed()
        assertEquals(1, consumed)
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithText("教师：教师乙").assertDoesNotExist()
        assertEquals(1, consumed)
    }

    private fun checkBoard(width: Int, height: Int, fontScale: Float = 1f) {
        val plan = coursePlan(courseText(), courseText(code = "PHY10001", name = "普通物理",
            schedule = "1-16周,星期日,第13节,良乡校区文萃楼A101"))
        val saved = SavedTimetable(SchoolEnvironment.calendar.semester, plan.courses, plan.meetings, 1)
        val courses = SchoolEnvironment.calendar.occurrences(saved, 8)
        var selected: String? = null
        val event = PersonalEvent("evening", "晚间自习", "图书馆", SchoolEnvironment.calendar.monday(8).plusDays(1).atTime(21, 15), 80, 1)
        var selectedEvent: String? = null
        var emptyDate: LocalDate? = null
        var emptyStart: LocalTime? = null
        compose.runOnUiThread {
            controller.get().setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    ScheduleTheme {
                        Box(Modifier.requiredSize(width.dp, height.dp)) {
                            TimetableBoard(SchoolEnvironment.calendar.monday(8), courses, onCourseClick = { selected = it.rule.id },
                                events = listOf(event), onEventClick = { selectedEvent = it.id },
                                onEmptyClick = { date, slot -> emptyDate = date; emptyStart = slot.start },
                                now = SchoolEnvironment.calendar.monday(8).atTime(10, 0))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val board = bounds("timetable-board")
        assertEquals(width.toFloat(), board.width, .1f)
        assertEquals(height.toFloat(), board.height, .1f)
        for (day in 1..7) {
            compose.onNodeWithTag("day-$day").assertIsDisplayed()
            contained(board, bounds("day-$day"))
        }
        for (row in 0 until 17) {
            compose.onNodeWithTag("slot-$row").assertIsDisplayed()
            contained(board, bounds("slot-$row"))
        }
        val clockBounds = mutableListOf<Rect>()
        val axis = CompactTimetableAxis()
        val time = DateTimeFormatter.ofPattern("HH:mm")
        for (boundary in axis.boundaries) {
            val line = if (boundary.row == axis.rowCount) bounds("slot-16").bottom else bounds("slot-${boundary.row}").top
            boundary.times.forEachIndexed { index, value ->
                val side = when {
                    boundary.row == 0 -> "Below"
                    boundary.row == axis.rowCount -> "Above"
                    boundary.times.size == 1 -> "Center"
                    index == 0 -> "Above"
                    else -> "Below"
                }
                val tag = "time-boundary-${boundary.row}-$side"
                compose.onNodeWithTag(tag).assertIsDisplayed().assertTextEquals(value.format(time))
                val clock = bounds(tag)
                contained(board, clock)
                val results = mutableListOf<TextLayoutResult>()
                compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                val text = results.single()
                assertFalse("Time must fit without clipping: $tag, box=$clock, text=${text.size}, " +
                    "font=${text.layoutInput.style.fontSize}, constraints=${text.layoutInput.constraints}, " +
                    "line=${text.getLineBottom(0)}, width=${text.getLineRight(0)}", text.hasVisualOverflow)
                when (side) {
                    "Above" -> {
                        assertEquals("End time must sit above its grid line", line - 1f, clock.bottom, .1f)
                        assertTrue(clock.top >= bounds("slot-${boundary.row - 1}").center.y)
                    }
                    "Below" -> {
                        assertEquals("Start time must sit below its grid line", line + 1f, clock.top, .1f)
                        assertTrue(clock.bottom <= bounds("slot-${boundary.row}").center.y)
                    }
                    else -> assertEquals("Identical end/start time appears once centered on the line", line, clock.center.y, .5f)
                }
                clockBounds += clock
            }
        }
        clockBounds.sortedBy { it.top }.zipWithNext().forEach { (first, second) ->
            assertTrue("Adjacent clock labels must not overlap: $first vs $second", first.bottom <= second.top)
        }
        compose.onAllNodes(hasScrollAction()).assertCountEquals(0)
        compose.onNodeWithTag("day-1").assertIsSelected()
        compose.onNodeWithTag("day-2").assertIsNotSelected()
        val today = bounds("today-column")
        assertEquals(bounds("day-1").left, today.left, .1f)
        assertEquals(bounds("day-1").right, today.right, .1f)
        val currentBlock = bounds("current-time-block")
        contained(board, currentBlock)
        assertEquals(bounds("slot-4").top, currentBlock.top, .1f)
        assertEquals(bounds("slot-4").bottom, currentBlock.bottom, .1f)
        assertMarkerColor(Color(0xFF344B71))
        listOf("09:35", "09:55", "12:20", "13:20").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("文萃楼F202", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText("良乡校区文萃楼F202", useUnmergedTree = true).assertCountEquals(0)
        val math = courses.first { it.rule.weekday == 1 }
        val block = bounds("course-${math.rule.id}")
        assertEquals(bounds("slot-4").top, block.top, 1.1f)
        assertEquals(bounds("slot-5").bottom, block.bottom, 1.1f)
        courses.forEach { item ->
            val card = bounds("course-${item.rule.id}")
            val day = bounds("day-${item.rule.weekday}")
            contained(board, card)
            assertTrue(card.left >= day.left - 1 && card.right <= day.right + 1)
        }
        compose.onNodeWithTag("course-${math.rule.id}").performTouchInput { click() }
        assertEquals(math.rule.id, selected)
        val eventCard = bounds("event-evening-1")
        contained(board, eventCard)
        assertEquals(bounds("slot-15").top, eventCard.top, 1.1f)
        assertTrue(eventCard.bottom > bounds("slot-16").top && eventCard.bottom < bounds("slot-16").bottom)
        compose.onNodeWithTag("event-evening-1").performClick()
        assertEquals("evening", selectedEvent)
        compose.onNodeWithTag("empty-5-15").performClick()
        assertEquals(SchoolEnvironment.calendar.monday(8).plusDays(5), emptyDate)
        assertEquals(LocalTime.of(21, 15), emptyStart)
    }

    private fun bounds(tag: String): Rect {
        val value = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        // The fixture uses mdpi so dp and physical pixel baselines have the same scale.
        return Rect(value.left.value, value.top.value, value.right.value, value.bottom.value)
    }

    private fun assertMarkerColor(expected: Color) {
        val marker = bounds("current-time-block")
        lateinit var image: Bitmap
        compose.runOnUiThread {
            val root = controller.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
        }
        // Sample the side border over a card, away from rounded corners and text.
        assertEquals(expected.toArgb(), image.getPixel((marker.left + 1).toInt(), marker.center.y.toInt()))
        image.recycle()
    }

    private fun contained(parent: Rect, child: Rect) {
        assertTrue("Element outside board: $child vs $parent", child.left >= parent.left - 1 && child.top >= parent.top - 1 &&
            child.right <= parent.right + 1 && child.bottom <= parent.bottom + 1)
    }
}
