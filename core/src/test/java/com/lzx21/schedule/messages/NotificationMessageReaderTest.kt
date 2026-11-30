package com.lzx21.schedule.messages

import android.app.Notification
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class NotificationMessageReaderTest {
    @Test fun inboxLinesKeepDistinctCandidatesAndFilterCredentialsPerLine() {
        val note = notification(Notification.EXTRA_TEXT_LINES to arrayOf<CharSequence>(
            "今天下午真的好冷", "明晚在图书馆自习", "明天19:00会议验证码123456", "请提交实验报告", "请提交实验报告"))
        assertEquals(listOf(NotificationMessage("明晚在图书馆自习", 800),
            NotificationMessage("请提交实验报告", 800)), NotificationMessageReader.read(note, 800))
    }

    @Test fun unusableExpandedTextDoesNotHideTheNormalBody() {
        val note = notification(Notification.EXTRA_BIG_TEXT to "收到一条新消息", Notification.EXTRA_TEXT to "周五补课")
        assertEquals(listOf(NotificationMessage("周五补课", 800)), NotificationMessageReader.read(note, 800))
        note.flags = Notification.FLAG_GROUP_SUMMARY
        assertTrue(NotificationMessageReader.read(note, 800).isEmpty())
    }

    @Suppress("DEPRECATION")
    @Test fun messagingStyleKeepsOriginalTimeAndOmitsDuplicatePresentationText() {
        val note = NotificationCompat.Builder(ApplicationProvider.getApplicationContext(), "test")
            .setContentText("后天19:00开会")
            .setStyle(NotificationCompat.MessagingStyle("本人").addMessage("周五补课", 500, "发件人"))
            .build()
        assertEquals(listOf(NotificationMessage("周五补课", 500)), NotificationMessageReader.read(note, 800))
    }

    private fun notification(vararg values: Pair<String, Any>) = Notification().apply {
        extras = Bundle().apply {
            for ((key, value) in values) {
                if (value is String) putCharSequence(key, value)
                else {
                    @Suppress("UNCHECKED_CAST")
                    putCharSequenceArray(key, value as Array<CharSequence>)
                }
            }
        }
    }
}
