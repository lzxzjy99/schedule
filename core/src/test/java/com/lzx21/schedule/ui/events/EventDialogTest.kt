package com.lzx21.schedule.ui.events

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.ui.theme.ScheduleTheme
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.ZoneId
import android.content.DialogInterface
import org.robolectric.shadows.ShadowDialog
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EventDialogTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>
    @Before fun setup() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java)
        controller.get().setTheme(R.style.Theme_LightTimetable)
        controller.setup().visible()
    }
    @After fun cleanup() {
        compose.runOnUiThread { controller.pause().stop().destroy() }
    }

    @Test fun `scrolling hour and minute wheels update the calculated end without a time range form`() {
        val draft = mutableStateOf(EventEditorState(PersonalEvent("new", "晚间自习", "", LocalDateTime.parse("2026-10-19T21:15"), 45)))
        compose.runOnUiThread {
            controller.get().setContent { ScheduleTheme {
                EventEditorDialog(draft.value, onTitle = { title -> draft.value = draft.value.copy(event = draft.value.event.copy(title = title)) }, onLocation = {}, onDuration = { h, m ->
                    draft.value = draft.value.copy(event = draft.value.event.copy(durationMinutes = h * 60 + m))
                }, onSave = {}, onDelete = {}, onDismiss = {}, presets = listOf("写作业", "开会"))
            } }
        }
        compose.onNodeWithTag("event-end").assertTextEquals("结束：10月19日 22:00")
        compose.onNodeWithText("开会").performClick()
        assertEquals("开会", draft.value.event.title)
        compose.onNodeWithTag("duration-minutes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("duration-hours").performScrollToIndex(1)
        compose.waitForIdle()
        assertEquals(105, draft.value.event.durationMinutes)
        compose.onNodeWithTag("event-end").assertTextEquals("结束：10月19日 23:00")
        compose.onNodeWithTag("duration-minutes").performScrollToIndex(20)
        compose.waitForIdle()
        assertEquals(80, draft.value.event.durationMinutes)
        compose.onNodeWithTag("event-end").assertTextEquals("结束：10月19日 22:35")
    }

    @Test fun `date picker and start wheels preserve duration and update end after confirmation`() {
        val draft = mutableStateOf(EventEditorState(PersonalEvent("edit", "晚间自习", "", LocalDateTime.parse("2026-10-19T21:15"), 45, 1)))
        showEditor(draft)
        compose.onNodeWithTag("event-start").performClick()
        compose.onNodeWithTag("event-start-date").performClick()
        compose.runOnUiThread {
            val picker = ShadowDialog.getLatestDialog() as android.app.DatePickerDialog
            assertEquals(LocalDate.of(2026, 9, 21), java.time.Instant.ofEpochMilli(picker.datePicker.minDate).atZone(com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.zone).toLocalDate())
            picker.datePicker.updateDate(2026, 9, 20)
            picker.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        }
        compose.onNodeWithTag("event-start-date").assertTextContains("2026年10月20日")
        compose.onNodeWithTag("start-hours").performScrollToIndex(23)
        compose.onNodeWithTag("start-minutes").performScrollToIndex(50)
        assertEquals(LocalDateTime.parse("2026-10-19T21:15"), draft.value.event.start)
        compose.onNodeWithTag("event-start-confirm").performClick()
        assertEquals(LocalDateTime.parse("2026-10-20T23:50"), draft.value.event.start)
        assertEquals(45, draft.value.event.durationMinutes)
        compose.onNodeWithTag("event-end").assertTextEquals("结束：次日 10月21日 00:35")
    }

    @Test fun `cancelling start edits leaves the original event and busy state disables opening the picker`() {
        val original = PersonalEvent("edit", "自习", "", LocalDateTime.parse("2026-10-19T21:15"), 45, 1)
        val draft = mutableStateOf(EventEditorState(original))
        showEditor(draft)
        compose.onNodeWithTag("event-start").performClick()
        compose.onNodeWithTag("start-hours").performScrollToIndex(10)
        compose.onNodeWithTag("event-start-cancel").performClick()
        assertEquals(original, draft.value.event)
        compose.onNodeWithTag("event-start").performClick()
        compose.onNodeWithTag("event-start-confirm").performClick()
        assertEquals(original, draft.value.event)
        compose.runOnIdle { draft.value = draft.value.copy(busy = true) }
        compose.onNodeWithTag("event-start").assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "w720dp-h411dp-mdpi")
    fun `start editor remains usable in landscape and includes an existing carry date`() {
        val original = PersonalEvent("carry", "跨周安排", "", LocalDateTime.parse("2026-09-20T23:50"), 45, 1)
        val draft = mutableStateOf(EventEditorState(original))
        showEditor(draft)
        compose.onNodeWithTag("event-start").performClick()
        compose.onNodeWithTag("start-hours").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("event-start-confirm").assertIsDisplayed()
        compose.onNodeWithTag("event-start-date").performScrollTo().performClick()
        compose.runOnUiThread {
            val picker = ShadowDialog.getLatestDialog() as android.app.DatePickerDialog
            assertEquals(LocalDate.of(2026, 9, 20), java.time.Instant.ofEpochMilli(picker.datePicker.minDate).atZone(com.lzx21.schedule.domain.time.SchoolEnvironment.calendar.zone).toLocalDate())
            picker.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        }
        compose.onNodeWithTag("event-start-confirm").performClick()
        assertEquals(original, draft.value.event)
    }

    private fun showEditor(draft: androidx.compose.runtime.MutableState<EventEditorState>) {
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme {
            EventEditorDialog(draft.value, onTitle = {}, onLocation = {}, onDuration = { h, m ->
                draft.value = draft.value.copy(event = draft.value.event.copy(durationMinutes = h * 60 + m))
            }, onStart = { start -> draft.value = draft.value.copy(event = draft.value.event.copy(start = start)) },
                onSave = {}, onDelete = {}, onDismiss = {})
        } } }
    }
}
