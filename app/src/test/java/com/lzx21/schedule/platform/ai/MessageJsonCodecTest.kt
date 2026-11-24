package com.lzx21.schedule.platform.ai

import com.lzx21.schedule.domain.messageimport.*
import java.time.*
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class MessageJsonCodecTest {
    private val input = MessageInput("明天下午三点在图书馆讨论，一小时。周五前交作业。", LocalDate.of(2026,11,17))
    private fun event() = JSONObject().put("title", "讨论").put("location", "图书馆").put("start", "2026-11-18T15:00")
        .put("duration_minutes",60).put("evidence", "明天下午三点在图书馆讨论，一小时。").put("kind", "event")
    private fun decode(vararg value: JSONObject) = MessageJsonCodec.decode(JSONObject().put("events",JSONArray(value.toList())).toString(),input)
    private fun rejected(value: String) {
        try { MessageJsonCodec.decode(value,input); fail("must reject") } catch (e: AiException) { assertEquals(AiIssue.RESPONSE,e.issue) }
    }
    @Test fun `multiple items and exact repeats are extracted separately`() {
        val result = decode(event(), event(), event().put("title","作业").put("kind","deadline").put("evidence","周五前交作业。"))
        assertEquals(2,result.size)
        assertEquals(LocalDateTime.parse("2026-11-18T15:00"),result.first().start)
        assertNull(result.last().start)
    }
    @Test fun `unknown time and duration stay unknown`() {
        val result = decode(event().put("start",JSONObject.NULL).put("duration_minutes",JSONObject.NULL)).single()
        assertNull(result.start); assertNull(result.duration)
    }
    @Test fun `deadline dates preserve optional time and never create a scheduled start`() {
        val deadline = event().put("kind", "deadline").put("title", "作业").put("evidence", "周五前交作业。")
            .put("deadline_date", "2026-11-20")
        val dateOnly = decode(deadline).single()
        assertNull(dateOnly.start)
        assertEquals(LocalDate.of(2026, 11, 20), dateOnly.deadline?.date)
        assertNull(dateOnly.deadline?.time)
        assertEquals(LocalTime.of(17, 30), decode(deadline.put("deadline_time", "17:30")).single().deadline?.time)
        assertNull(decode(event().put("deadline_date", "2026-11-20")).single().deadline)
    }
    @Test fun `invalid schema evidence and times are rejected`() {
        val invalid = listOf(event().put("evidence","原文没有"), event().put("title","x".repeat(81)),
            event().put("location",false),event().put("start","2026-11-18T15:00:01"),event().put("start","1969-01-01T00:00"),
            event().put("duration_minutes",1.5),event().put("duration_minutes","60"),event().put("duration_minutes",0),
            event().put("duration_minutes",100001),event().put("kind","command"))
        invalid.forEach { rejected(JSONObject().put("events",JSONArray().put(it)).toString()) }
        listOf("", "not json", "{}", "{\"events\":[null]}").forEach(::rejected)
    }
    @Test fun `unsupported duration remains visible for user correction`() { assertEquals(2880, decode(event().put("duration_minutes",2880)).single().duration) }
    @Test fun `source date timezone and text are data fields`() {
        val payload=MessageJsonCodec.payload(input)
        assertEquals("2026-11-17",payload.getString("source_date"))
        assertEquals("Asia/Shanghai",payload.getString("timezone"))
        assertEquals(input.text,payload.getString("text")); assertTrue(payload.isNull("original_send_time"))
    }
    @Test fun `blank truncated envelopes do not become empty event results`() {
        listOf("length","content_filter").forEach { reason ->
            try { DeepSeekMessageExtractor.decodeEnvelope("{\"choices\":[{\"finish_reason\":\"$reason\",\"message\":{\"content\":\"{}\"}}]}",input); fail() }
            catch(e:AiException) { assertEquals(AiIssue.RESPONSE,e.issue) }
        }
        val envelope = JSONObject().put("choices",JSONArray().put(JSONObject().put("finish_reason","stop")
            .put("message",JSONObject().put("content","{\"events\":[]}")))).toString()
        assertTrue(DeepSeekMessageExtractor.decodeEnvelope(envelope,input).isEmpty())
    }
}
