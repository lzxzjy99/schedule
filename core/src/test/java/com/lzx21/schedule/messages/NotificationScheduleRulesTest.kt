package com.lzx21.schedule.messages

import com.lzx21.schedule.domain.messageimport.*
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class NotificationScheduleRulesTest {
    private val rules = NotificationScheduleRules
    private val date = LocalDate.of(2026, 11, 19)
    private val now = date.atTime(22, 0)
    private val announcement = "明天 19:00–20:00 在图书馆开组会"

    @Test fun onlySupportedSourcePackagesAndLikelyCalendarMessagesAreSelected() {
        assertEquals(MessageSource.WECHAT, rules.source("com.tencent.mm"))
        assertEquals(MessageSource.QQ, rules.source("com.tencent.mobileqq"))
        assertEquals(MessageSource.DINGTALK, rules.source("com.alibaba.android.rimet"))
        assertNull(rules.source("not.a.supported.app"))
        assertNull(rules.candidate("你收到了一条新消息"))
        assertNull(rules.candidate("明天19:00会议登录验证码是123456"))
        assertEquals(announcement, rules.candidate(announcement))
        assertNotNull(rules.candidate("作业请于周五前提交"))
    }

    @Test fun commonChatDatesAndDeadlineWithoutTimeReachReview() {
        listOf("11／27 １５：３０ 去图书馆", "明晚在图书馆自习", "请提交实验报告", "周五补课").forEach {
            assertEquals(it, rules.candidate(it))
        }
        assertNull(rules.candidate("今天下午真的好冷"))
        assertNull(rules.candidate("明天 １９：００ 会议，动态口令 123456"))
    }

    @Test fun autoAddVerifiesDateTimeAndDurationAgainstOneClearAnnouncement() {
        assertTrue(canAdd(announcement))
        assertTrue(canAdd("2026年11月20日 19:00至20:00 在图书馆开组会"))
        assertFalse(canAdd(announcement, start = date.atTime(19, 0)))
        assertFalse(canAdd(announcement, duration = 45))
        assertFalse(canAdd(announcement, location = "教学楼"))
        assertFalse(canAdd("11月20日 19:00–20:00 在图书馆开组会"))
        assertFalse(canAdd("明天晚上 7:00–8:00 在图书馆开组会"))
        assertFalse(canAdd(announcement + "，21:00–22:00 还有一场"))
    }

    @Test fun questionsChangesAndDeadlinesNeverAutoAdd() {
        assertFalse(canAdd(announcement + "吗？"))
        assertFalse(canAdd(announcement + "，具体时间待定"))
        assertFalse(canAdd("改到" + announcement))
        assertFalse(canAdd("取消：" + announcement))
        assertFalse(canAdd("有关" + announcement + "的纪要"))
        assertFalse(canAdd(announcement, issue = DraftIssue.DEADLINE))
        assertFalse(canAdd(announcement, issue = DraftIssue.DEFAULT_DURATION))
    }

    private fun canAdd(text: String, start: LocalDateTime = date.plusDays(1).atTime(19, 0), duration: Int = 60,
        location: String = "图书馆", issue: DraftIssue? = null): Boolean {
        val batch = MessageBatch("batch", text, date, 0, AnalysisPhase.READY, 1, 45, null, MessageSource.WECHAT)
        val draft = MessageDraft("draft", batch.id, "组会", location, start, duration, text, SuggestionKind.EVENT,
            setOfNotNull(issue), 0, null, false)
        return rules.canAutoAdd(batch, draft, now)
    }
}
