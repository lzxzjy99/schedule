package com.lzx21.schedule.ui.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.SettingsIssue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.lzx21.schedule.platform.reminder.ReminderMode
import com.lzx21.schedule.platform.reminder.ReminderStatus
import com.lzx21.schedule.ui.theme.ScheduleTheme
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>
    @Before fun setup() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java)
        controller.get().setTheme(R.style.Theme_LightTimetable)
        controller.setup().visible()
    }
    @After fun cleanup() { compose.runOnUiThread { controller.pause().stop().destroy() } }
    @Test fun `ringtone chooser uses document picker and reset takes effect immediately`() {
        val context = controller.get()
        val tones = com.lzx21.schedule.platform.reminder.ReminderToneStore(context)
        val source = java.io.File.createTempFile("ringtone", ".wav", context.cacheDir).apply { writeText("sample") }
        org.robolectric.shadows.ShadowMediaPlayer.setMediaInfoProvider { org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(4000, 0) }
        tones.importAudio(android.net.Uri.fromFile(source))
        try {
            compose.runOnUiThread { context.setContent { ScheduleTheme { RingtoneSettings(enabled = true) } } }
            compose.onNodeWithTag("ringtone-reset").assertIsEnabled()
            compose.onNodeWithTag("ringtone-select").performClick()
            val intent = shadowOf(context).nextStartedActivityForResult.intent
            assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT, intent.action)
            assertTrue(intent.getStringArrayExtra(android.content.Intent.EXTRA_MIME_TYPES)!!.contains("audio/*"))
            compose.onNodeWithTag("ringtone-reset").performClick()
            compose.waitUntil(5000) { tones.selected() == null }
            compose.waitForIdle()
            compose.onNodeWithTag("ringtone-name").assertTextEquals("默认铃声")
            compose.onNodeWithTag("ringtone-reset").assertIsNotEnabled()
        } finally { tones.reset(); source.delete() }
    }
    @Test fun `settings expose corrected anchor editable presets interval and semester selection`() {
        val state = mutableStateOf(SettingsUiState(draft = SettingsDraft(AppSettings())))
        var saved: AppSettings? = null
        compose.runOnUiThread {
            controller.get().setContent { ScheduleTheme {
                SettingsScreen(state.value, onChange = { change -> state.value = state.value.copy(draft = change(state.value.draft!!)) },
                    onSave = { saved = state.value.draft!!.value() }, onReload = {}, onCheck = {}, onSchool = {}, onClose = {})
            } }
        }
        compose.onNodeWithTag("settings-monday").assertIsDisplayed()
        compose.onNodeWithText("第1周起点：2026年9月21日（周一）").assertIsDisplayed()
        compose.onNodeWithText("第二学期").performClick()
        compose.onNodeWithTag("settings-presets").performScrollTo().performTextReplacement("写作业\n开会\n实验")
        compose.onNodeWithTag("settings-interval").performScrollTo().performTextReplacement("90")
        compose.onNodeWithText("保存", substring = false).performClick()
        assertEquals(2, saved!!.term)
        assertEquals(listOf("写作业", "开会", "实验"), saved!!.eventPresets)
        assertEquals(90, saved!!.refreshMinutes)
    }
    @Test fun `reminder default lead switch and notification permission action are exposed`() {
        val state = mutableStateOf(SettingsUiState(draft = SettingsDraft(AppSettings())))
        var permissions = 0
        var saved: AppSettings? = null
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme {
            SettingsScreen(state.value, onChange = { update -> state.value = state.value.copy(draft = update(state.value.draft!!)) },
                onSave = { saved = state.value.draft!!.value() }, onReload = {}, onCheck = {}, onSchool = {}, onClose = {},
                reminderStatus = ReminderStatus(ReminderMode.BLOCKED), onNotifications = { permissions++ })
        } } }
        compose.onNodeWithTag("settings-reminder-minutes").performScrollTo().assertTextContains("30")
        compose.onNodeWithTag("settings-event-reminder-minutes").performScrollTo().assertTextContains("10")
        compose.onNodeWithText("开启通知").performScrollTo().performClick()
        assertEquals(1, permissions)
        compose.onNodeWithTag("settings-event-reminder-minutes").performScrollTo().performTextReplacement("15")
        compose.onNodeWithTag("settings-reminder-minutes").performScrollTo().performTextReplacement("45")
        compose.onNodeWithTag("settings-reminders-enabled").performScrollTo().performClick()
        compose.onNodeWithText("保存", substring = false).performClick()
        assertEquals(45, saved!!.reminderMinutes)
        assertFalse(saved!!.remindersEnabled)
        assertTrue(saved!!.eventRemindersEnabled)
        assertEquals(15, saved!!.eventReminderMinutes)
    }

    @Test fun `real delayed test and stop actions are available and invalid event lead scrolls into view`() {
        val state = mutableStateOf(SettingsUiState(draft = SettingsDraft(AppSettings())))
        var delayed = 0
        var stopped = 0
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme {
            SettingsScreen(state.value, onChange = { update -> state.value = state.value.copy(draft = update(state.value.draft!!), validationIssue = null) },
                onSave = { state.value = state.value.copy(validationIssue = state.value.draft!!.validationIssue()) },
                onReload = {}, onCheck = {}, onSchool = {}, onClose = {},
                reminderStatus = ReminderStatus(ReminderMode.SCHEDULED, access = com.lzx21.schedule.platform.reminder.ReminderAccess(true, true)),
                onDelayedTest = { delayed++ }, onStop = { stopped++ })
        } } }
        compose.onNodeWithText("30秒后试响").performScrollTo().performClick()
        compose.onNodeWithText("停止响铃").performScrollTo().performClick()
        assertEquals(1, delayed)
        assertEquals(1, stopped)
        compose.onNodeWithTag("settings-event-reminder-minutes").performScrollTo().performTextReplacement("1441")
        compose.onNodeWithText("保存", substring = false).performClick()
        assertEquals(SettingsIssue.EVENT_REMINDER, state.value.validationIssue)
        compose.onNodeWithTag("settings-event-reminder-minutes").assertIsDisplayed()
        compose.onNodeWithText("日程提前时间应为0—1440分钟。").assertIsDisplayed()
    }

    @Test fun `saving an invalid interval reveals the field specific error without unrelated warnings`() {
        val state = mutableStateOf(SettingsUiState(draft = SettingsDraft(AppSettings(), interval = "4")))
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme(darkTheme = true) {
            SettingsScreen(state.value, onChange = { update -> state.value = state.value.copy(draft = update(state.value.draft!!), validationIssue = null) },
                onSave = { state.value = state.value.copy(validationIssue = state.value.draft!!.validationIssue()) },
                onReload = {}, onCheck = {}, onSchool = {}, onClose = {})
        } } }
        compose.onNodeWithText("保存", substring = false).performClick()
        assertEquals(SettingsIssue.INTERVAL, state.value.validationIssue)
        compose.onNodeWithTag("settings-interval").assertIsDisplayed()
        compose.onNodeWithText("检查间隔应为0或15—43200分钟。").assertIsDisplayed()
        compose.onNodeWithText("常用日程标题不能重复。").assertDoesNotExist()
        compose.onNodeWithTag("settings-interval").performTextReplacement("90")
        assertNull(state.value.validationIssue)
        compose.onNodeWithText("检查间隔应为0或15—43200分钟。").assertDoesNotExist()
    }

    @Test fun `success and failure feedback stays readable and visually distinct in light and dark themes`() {
        val dark = mutableStateOf(false)
        val message = mutableStateOf(SettingsMessage.SAVED)
        var background = Color.Unspecified
        compose.runOnUiThread { controller.get().setContent { ScheduleTheme(darkTheme = dark.value) {
            background = MaterialTheme.colorScheme.surface
            SettingsScreen(SettingsUiState(draft = SettingsDraft(AppSettings()), message = message.value),
                onChange = {}, onSave = {}, onReload = {}, onCheck = {}, onSchool = {}, onClose = {})
        } } }
        fun textColor(): Color {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag("settings-feedback").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val color = layouts.single().layoutInput.style.color
            val a = color.luminance(); val b = background.luminance()
            assertTrue((maxOf(a, b) + .05f) / (minOf(a, b) + .05f) >= 4.5f)
            return color
        }
        repeat(2) { index ->
            compose.runOnIdle { dark.value = index == 1; message.value = SettingsMessage.SAVED }
            compose.onNodeWithText("设置已保存").assertIsDisplayed()
            val success = textColor()
            compose.runOnIdle { message.value = SettingsMessage.SAVE_FAILED }
            compose.onNodeWithText("保存失败，原设置未更改。").assertIsDisplayed()
            assertNotEquals(success, textColor())
        }
    }
}
