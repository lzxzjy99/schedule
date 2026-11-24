package com.lzx21.schedule.ui.messageimport

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelStore
import com.lzx21.schedule.FakeEventRepository
import com.lzx21.schedule.FakeSettingsRepository
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.model.*
import com.lzx21.schedule.domain.repository.*
import com.lzx21.schedule.platform.ai.AiSettings
import com.lzx21.schedule.ui.events.EventEditorViewModel
import com.lzx21.schedule.ui.theme.ScheduleTheme
import java.time.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,qualifiers="w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MessageImportScreenTest {
    @get:Rule val compose=createEmptyComposeRule()
    private lateinit var activity:ActivityController<ComponentActivity>
    private val models=ViewModelStore()
    private val date=LocalDate.of(2026,11,17)
    private val batch=MessageBatch("batch","明天下午讨论",date,1,AnalysisPhase.READY,1,45,null)
    private val draft=MessageDraft("batch:0","batch","讨论","图书馆",date.plusDays(1).atTime(15,0),45,
        "明天下午讨论",SuggestionKind.EVENT,setOf(DraftIssue.DEFAULT_DURATION),0,null,false)
    private val inbox=MutableStateFlow(MessageInbox(listOf(batch),listOf(draft)))
    private val events=FakeEventRepository()
    private val repo=object:MessageRepository {
        override fun observe()=inbox
        override suspend fun prepare(input:MessageInput,defaultDuration:Int)=batch.copy(phase=AnalysisPhase.PROCESSING)
        override suspend fun dismissBatch(id: String) = Unit
        override suspend fun finish(batch:MessageBatch,events:List<EventSuggestion>)=false
        override suspend fun fail(batch:MessageBatch,issue:AiIssue) {}
        override suspend fun edit(id:String,event:PersonalEvent,startKnown:Boolean):EventSaveResult {
            inbox.value=inbox.value.copy(drafts=listOf(draft.copy(title=event.title,start=event.start.takeIf { startKnown },revision=1)))
            return EventSaveResult.Saved
        }
        override suspend fun confirm(id:String,event:PersonalEvent,conflicts:List<ScheduleConflict>)=events.save(event,conflicts)
        override suspend fun ignore(id:String,revision:Long) {}
        override suspend fun savedEvent(id:String):PersonalEvent?=null
        override suspend fun clear() {}
    }
    @Before fun setup() {
        activity=Robolectric.buildActivity(ComponentActivity::class.java)
        activity.get().setTheme(R.style.Theme_LightTimetable);activity.setup().visible()
    }
    @After fun cleanup() { compose.runOnUiThread { models.clear();activity.pause().stop().destroy() } }
    private fun show() {
        compose.runOnUiThread {
            val model=MessageImportViewModel(repo,AnalyzeMessages(repo,object:MessageExtractor {
                override suspend fun extract(input:MessageInput):List<EventSuggestion> = throw AiException(AiIssue.KEY_REQUIRED)
            }),events,AiSettings(activity.get())).also { models.put("import",it) }
            val editor=EventEditorViewModel(model.editorRepository) { model.saved() }.also { models.put("editor",it) }
            model.startKnown={editor.state.value?.startConfirmed==true}
            activity.get().setContent { ScheduleTheme { MessageImportScreen(model,editor,FakeSettingsRepository(),{}) } }
        }
    }
    @Test fun `editing draft does not write formal events and confirmation uses current editor values`() {
        show()
        compose.onNodeWithText("修改草稿").performScrollTo().performClick()
        compose.onNodeWithTag("event-title").performTextReplacement("先保存草稿")
        compose.onNodeWithText("保存草稿").performClick()
        compose.waitForIdle();assertTrue(events.writes.isEmpty())
        compose.onNodeWithText("加入日程").performScrollTo().performClick()
        compose.onNodeWithTag("event-title").performTextReplacement("人工核对后讨论")
        compose.onNodeWithText("保存日程").performClick()
        compose.waitForIdle()
        assertEquals("人工核对后讨论",events.writes.single().first.title)
    }
    @Test fun `unknown start is not presented as midnight and cannot be confirmed`() {
        inbox.value=MessageInbox(listOf(batch),listOf(draft.copy(start=null)))
        show()
        compose.onNodeWithText("加入日程").performScrollTo().performClick()
        compose.onNodeWithText("补充开始时间 · 待补充").assertIsDisplayed()
        compose.onNodeWithTag("event-end").assertDoesNotExist()
        compose.onNodeWithText("保存日程").performClick()
        compose.onNodeWithText("请先补充开始时间，再加入日程。").performScrollTo().assertIsDisplayed()
        assertTrue(events.writes.isEmpty())
    }
    @Test fun `missing API key is an explicit failure and paste input remains editable`() {
        inbox.value=MessageInbox()
        show()
        compose.onNodeWithTag("message-input").performTextInput("明天下午三点讨论")
        compose.onNodeWithText("识别为日程草稿").performScrollTo().performClick()
        compose.onNodeWithText("请先在 AI 设置中填写 API 密钥").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("message-input").performScrollTo().assertTextContains("明天下午三点讨论").assertIsEnabled()
        assertTrue(events.writes.isEmpty())
    }
}

