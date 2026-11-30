package com.lzx21.schedule.messages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.domain.messageimport.MessageDraft
import com.lzx21.schedule.domain.messageimport.SuggestionKind
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class PastedMessageClipboardTest {
    @Test fun clearsOnlyTheSubmittedClip() {
        val clipboard = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("", "原消息"))
        val stamp = clipboard.primaryClipDescription!!.timestamp
        clipboard.clearUsedText(stamp + 1, "原消息")
        clipboard.clearUsedText(stamp, "新消息")
        assertEquals("原消息", clipboard.primaryClip!!.getItemAt(0).text)
        clipboard.clearUsedText(stamp, "原消息")
        assertFalse(clipboard.hasPrimaryClip())
    }

    @Test fun pasteRemainsUntilAtLeastOneItemSavedAndNoDraftIsOutstanding() {
        val first = MessageDraft("one", "source", "组会", "", null, 45, "原文", SuggestionKind.EVENT,
            emptySet(), 0, null, false)
        val second = first.copy(id = "two")
        val saved = first.copy(savedEventId = "event")
        assertFalse(pasteBatchFinished(emptyList(), "source"))
        assertFalse(pasteBatchFinished(listOf(saved, second), "source"))
        assertFalse(pasteBatchFinished(listOf(first.copy(ignored = true)), "source"))
        assertTrue(pasteBatchFinished(listOf(saved, second.copy(ignored = true)), "source"))
    }
}
