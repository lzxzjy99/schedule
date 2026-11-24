package com.lzx21.schedule.ui.home

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.lzx21.schedule.coursePlan
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.time.SchoolEnvironment
import com.lzx21.schedule.ui.theme.ScheduleTheme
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
class WeekSwipeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>
    private val state = mutableStateOf(TimetableUiState(loading = false, week = 5, eventsLoading = false))
    private var created = 0
    private var moved = 0
    @Before fun setup() { controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible() }
    @After fun cleanup() { compose.runOnUiThread { controller.pause().stop().destroy() } }

    private fun content() { compose.runOnUiThread { controller.get().setContent { ScheduleTheme {
        ScheduleHomeScreen(state.value, onPreviousWeek = { moved--; state.value = state.value.copy(week = state.value.week - 1) },
            onNextWeek = { moved++; state.value = state.value.copy(week = state.value.week + 1) },
            onCurrentWeek = {}, onRetry = {}, onImportClick = {}, onCreateEvent = { _, _ -> created++ }, onEditEvent = {})
    } } } }

    @Test fun `left and right swipes change one week and do not create events`() {
        content()
        compose.onNodeWithTag("timetable-board").performTouchInput { swipeLeft() }
        compose.onNodeWithText("第 6 周").assertIsDisplayed()
        compose.onNodeWithTag("timetable-board").performTouchInput { swipeRight() }
        compose.onNodeWithText("第 5 周").assertIsDisplayed()
        assertEquals(0, moved)
        assertEquals(0, created)
        compose.onNodeWithTag("empty-2-0").performTouchInput { click() }
        assertEquals(1, created)
    }

    @Test fun `short vertical and cancelled gestures do not change weeks`() {
        content()
        compose.onNodeWithTag("timetable-board").performTouchInput {
            down(center); moveBy(Offset(-30f, 0f)); up()
        }
        compose.onNodeWithTag("timetable-board").performTouchInput { swipeUp() }
        compose.onNodeWithTag("timetable-board").performTouchInput {
            down(center); moveBy(Offset(-100f, 0f)); cancel()
        }
        assertEquals(0, moved)
        assertEquals(0, created)
    }

    @Test fun `first and last supported weeks and loading block invalid swipes`() {
        state.value = state.value.copy(week = 1)
        content()
        compose.onNodeWithTag("timetable-board").performTouchInput { swipeRight() }
        assertEquals(1, state.value.week)
        compose.runOnIdle { state.value = state.value.copy(week = 60) }
        compose.onNodeWithTag("timetable-board").performTouchInput { swipeLeft() }
        assertEquals(60, state.value.week)
        compose.runOnIdle { state.value = state.value.copy(loading = true) }
        compose.onRoot().performTouchInput { swipeLeft() }
        assertEquals(0, moved)
    }

    @Test fun `swipe starting on course does not open details and a tap still does`() {
        val plan = coursePlan(courseText())
        val saved = SavedTimetable(state.value.settings.semester, plan.courses, plan.meetings, 1)
        state.value = state.value.copy(saved = saved, occurrences = SchoolEnvironment.calendar.occurrences(saved, 5))
        content()
        val tag = "course-${saved.meetings.single().id}"
        compose.onNodeWithTag(tag).performTouchInput {
            down(center); moveBy(Offset(150f, 0f)); up()
        }
        assertEquals(-1, moved)
        compose.onNodeWithText("教师：教师甲").assertDoesNotExist()
        compose.onNodeWithTag("timetable-board").performTouchInput { swipeLeft() }
        assertEquals(0, moved)
        compose.onNodeWithTag(tag).performTouchInput { click() }
        compose.onNodeWithText("教师：教师甲").assertIsDisplayed()
    }
}
