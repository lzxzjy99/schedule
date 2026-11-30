package com.lzx21.schedule.messages

import com.lzx21.schedule.domain.messageimport.MessageBatch
import com.lzx21.schedule.domain.messageimport.MessageDraft
import com.lzx21.schedule.domain.messageimport.MessageSource
import com.lzx21.schedule.domain.messageimport.SuggestionKind
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

internal object NotificationScheduleRules {
    private val schedule = Regex("开会|会议|组会|班会|例会|集合|上课|讲座|培训|面试|考试|签到|研讨|讨论|答辩|预约|彩排|活动|提醒|改期|取消|截止|提交|报名|作业|约在|meet(?:ing)?|deadline", RegexOption.IGNORE_CASE)
    private val extraActivity = Regex("自习|取快递|聚餐|吃饭|上机|值班|交作业|交报告|交材料|交实验报告|截止时间|补课")
    private val deadline = Regex("截止|(?:请|记得|务必|需要).{0,12}(?:提交|交作业|交报告|交材料|交实验报告)|报名截至|due\\b|deadline", RegexOption.IGNORE_CASE)
    private val calendar = Regex("今天|明[天早晚日]|后天|今晚|今早|今晨|周末|(?:周|星期|礼拜)[一二三四五六日天1-7]|\\d{1,2}[月日号]|(?<![\\d/])\\d{1,2}[/.-]\\d{1,2}(?![\\d/.-])|\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|today|tomorrow", RegexOption.IGNORE_CASE)
    private val explicitClock = Regex("\\d{1,2}[:：]\\d{2}|[0-9一二三四五六七八九十两]{1,3}[点时]|\\d{1,2}\\s*[ap]\\.?m\\b", RegexOption.IGNORE_CASE)
    private val timeOfDay = Regex("凌晨|早上|上午|中午|下午|傍晚|晚上")
    private val secret = Regex("验证码|校验码|短信码|动态口令|一次性密码|登录密码|登录口令|支付密码|交易密码|verification code|one[ -]time password|\\botp\\b", RegexOption.IGNORE_CASE)
    private val reviewOnly = Regex("改期|改时|改为|改到|调整|提前|推迟|延后|取消|延迟|暂停|延期|另行|变更|待定|暂定|预计|可能|拟于|原定|截止|之前|要不要|是否|能否|要是|如果|假如|不一定|或是|或者|开不开|还没|不开|不办|不举行|不召开|不参加|不用|不要|已结束|已完成|纪要|上次|回放|[?？]|\\b(?:reschedul\\w*|cancel\\w*|tentative|deadline)\\b", RegexOption.IGNORE_CASE)
    private val fullDate = Regex("(?<!\\d)(\\d{4})[-/年](\\d{1,2})[-/月](\\d{1,2})(?:日)?(?!\\d)")
    private val relativeDate = Regex("今天|明天|后天")
    // Automatically trust only a single 24-hour time range the model reproduced exactly.
    private val range = Regex("(?<![\\d:：])([01]?\\d|2[0-3])[:：]([0-5]\\d)\\s*(?:[-–—~～至到])\\s*([01]?\\d|2[0-3])[:：]([0-5]\\d)(?![\\d:：])")
    private val meridiem = Regex("凌晨|清晨|早上|上午|中午|下午|傍晚|晚上|[ap]\\.?m\\.?\\b", RegexOption.IGNORE_CASE)

    fun source(packageName: String) = when (packageName) {
        "com.tencent.mm" -> MessageSource.WECHAT
        "com.tencent.mobileqq", "com.tencent.tim" -> MessageSource.QQ
        "com.alibaba.android.rimet" -> MessageSource.DINGTALK
        else -> null
    }

    fun containsSecret(text: CharSequence?) = text != null && secret.containsMatchIn(normalize(text))

    private fun normalize(text: CharSequence): String = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)

    fun candidate(text: CharSequence?): String? {
        val value = text?.toString()?.trim()?.takeIf { it.length in 4..2_000 } ?: return null
        // Normalize only the matching surface. Keep the original text for AI evidence and review.
        val normalized = normalize(value)
        if (secret.containsMatchIn(normalized)) return null
        val hasDate = calendar.containsMatchIn(normalized)
        val hasTime = explicitClock.containsMatchIn(normalized)
        val hasActivity = schedule.containsMatchIn(normalized) || extraActivity.containsMatchIn(normalized)
        return value.takeIf {
            deadline.containsMatchIn(normalized) || hasDate && hasTime ||
                hasActivity && (hasDate || hasTime || timeOfDay.containsMatchIn(normalized))
        }
    }

    fun canAutoAdd(batch: MessageBatch, draft: MessageDraft, now: LocalDateTime): Boolean {
        val start = draft.start ?: return false
        if (batch.source == MessageSource.PASTE || draft.kind != SuggestionKind.EVENT || start <= now ||
            draft.issues.isNotEmpty() ||
            !batch.text.contains(draft.evidence) || reviewOnly.containsMatchIn(batch.text) ||
            !schedule.containsMatchIn(draft.evidence) || meridiem.containsMatchIn(batch.text) ||
            !draft.evidence.contains(draft.title) ||
            (draft.location.isNotEmpty() && !draft.evidence.contains(draft.location))) return false
        val time = range.findAll(batch.text).singleOrNull() ?: return false
        if (!draft.evidence.contains(time.value)) return false
        val (_, sh, sm, eh, em) = time.groupValues
        val from = LocalTime.of(sh.toInt(), sm.toInt())
        val to = LocalTime.of(eh.toInt(), em.toInt())
        val date = explicitDate(batch.text, draft.evidence, batch.date) ?: return false
        return from < to && start == date.atTime(from) && draft.duration == Duration.between(from, to).toMinutes().toInt()
    }

    private fun explicitDate(text: String, evidence: String, base: LocalDate): LocalDate? {
        val dates = fullDate.findAll(text).toList()
        val relative = relativeDate.findAll(text).toList()
        val match = (dates + relative).singleOrNull() ?: return null
        if (!evidence.contains(match.value)) return null
        return runCatching {
            when {
                dates.isNotEmpty() -> LocalDate.of(match.groupValues[1].toInt(), match.groupValues[2].toInt(), match.groupValues[3].toInt())
                else -> base.plusDays(when (match.value) { "明天" -> 1; "后天" -> 2; else -> 0 })
            }
        }.getOrNull()
    }
}
