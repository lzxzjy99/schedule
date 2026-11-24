package com.lzx21.schedule.platform.importer

import com.lzx21.schedule.domain.importer.SnapshotValidator
import com.lzx21.schedule.domain.importer.TimetableSnapshot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TimetableCaptureDecoderTest {
    private val header = listOf("节次", "周一", "周二", "周三", "周四", "周五")

    @Test
    fun `decodes evaluateJavascript double encoded string and preserves escaped course text`() {
        val course = "高等代数\n教室：\"文萃楼\"\\A区\t教师：张老师 🧮 {内容} [时间]"
        val rows = listOf(header, listOf("1–2节", course))

        assertEquals(
            CaptureResult.Success(TimetableSnapshot(rows)),
            TimetableCaptureDecoder.decodeJavascriptResult(callback(rows)),
        )
    }

    @Test
    fun `decoded rows use validator normalization`() {
        val rows = listOf(listOf(" "), header.map { " $it " }, listOf(" 1节 ", " 数学分析 ", " "))
        assertEquals(
            CaptureResult.Success(TimetableSnapshot(listOf(header, listOf("1节", "数学分析", "")))),
            TimetableCaptureDecoder.decodeJavascriptResult(callback(rows)),
        )
    }

    @Test
    fun `known script statuses map to fixed issues`() {
        mapOf(
            "unsupported" to CaptureIssue.UNSUPPORTED_LAYOUT,
            "multiple" to CaptureIssue.MULTIPLE_TABLES,
            "too_large" to CaptureIssue.TOO_LARGE,
            "empty" to CaptureIssue.EMPTY,
        ).forEach { (status, issue) ->
            rejected(issue, encoded(JSONObject().put("status", status)))
        }
    }

    @Test
    fun `unknown missing and nonstring statuses are invalid`() {
        listOf("unknown", "OK", 1, true, JSONObject.NULL, JSONArray(), JSONObject()).forEach {
            rejected(CaptureIssue.INVALID_RESPONSE, encoded(JSONObject().put("status", it)))
        }
        rejected(CaptureIssue.INVALID_RESPONSE, encoded(JSONObject()))
    }

    @Test
    fun `outer callback and inner content must have exact expected types`() {
        listOf("null", "false", "1", "{}", "[]", "\"null\"", "\"[]\"", "\"true\"").forEach {
            rejected(CaptureIssue.INVALID_RESPONSE, it)
        }
        rejected(CaptureIssue.INVALID_RESPONSE, JSONObject().put("status", "empty").toString())
        rejected(CaptureIssue.INVALID_RESPONSE, "'{}'")
    }

    @Test
    fun `malformed json and trailing data are invalid`() {
        listOf("", "not JSON", "\"unterminated", "\"bad\\xescape\"").forEach {
            rejected(CaptureIssue.INVALID_RESPONSE, it)
        }
        listOf("{", "{\"status\":", "{\"status\":\"ok\",\"rows\":[}").forEach {
            rejected(CaptureIssue.INVALID_RESPONSE, JSONObject.quote(it))
        }
        val validInner = JSONObject().put("status", "empty").toString()
        rejected(CaptureIssue.INVALID_RESPONSE, JSONObject.quote("$validInner trailing"))
        rejected(CaptureIssue.INVALID_RESPONSE, "${JSONObject.quote(validInner)} trailing")
        rejected(CaptureIssue.INVALID_RESPONSE, JSONObject.quote("$validInner{}"))
    }

    @Test
    fun `rows must be an array and every row must be an array`() {
        listOf(JSONObject.NULL, "[]", 1, true, JSONObject()).forEach { value ->
            rejected(CaptureIssue.INVALID_RESPONSE, responseWithRows(value))
            rejected(CaptureIssue.INVALID_RESPONSE, responseWithRows(JSONArray().put(value)))
        }
        rejected(CaptureIssue.INVALID_RESPONSE, encoded(JSONObject().put("status", "ok")))
    }

    @Test
    fun `nonstring cells are rejected without coercion`() {
        listOf(JSONObject.NULL, 42, true, JSONObject(), JSONArray()).forEach { value ->
            val rows = JSONArray().put(JSONArray(header)).put(JSONArray().put(value))
            rejected(CaptureIssue.INVALID_RESPONSE, responseWithRows(rows))
        }
    }

    @Test
    fun `callback size is checked before json decoding and includes exact boundary`() {
        rejected(
            CaptureIssue.TOO_LARGE,
            "x".repeat(TimetableCaptureDecoder.MAX_CALLBACK_CHARS + 1),
        )
        rejected(
            CaptureIssue.INVALID_RESPONSE,
            "x".repeat(TimetableCaptureDecoder.MAX_CALLBACK_CHARS),
        )
    }

    @Test
    fun `validator size limits map to too large without truncation`() {
        val cases = listOf(
            listOf(header) + List(SnapshotValidator.MAX_ROWS) { emptyList() },
            listOf(header, List(SnapshotValidator.MAX_COLUMNS + 1) { "" }),
            listOf(header, listOf("课".repeat(SnapshotValidator.MAX_CELL_CHARS + 1))),
        )
        cases.forEach { rejected(CaptureIssue.TOO_LARGE, callback(it)) }
    }

    @Test
    fun `empty rows and missing weekday structure map to specific issues`() {
        rejected(CaptureIssue.EMPTY, callback(emptyList()))
        rejected(CaptureIssue.EMPTY, callback(listOf(listOf(" ", "\n\t"))))
        rejected(CaptureIssue.UNSUPPORTED_LAYOUT, callback(listOf(listOf("统一身份认证", "用户名"))))
        rejected(CaptureIssue.UNSUPPORTED_LAYOUT, callback(listOf(header.dropLast(1))))
    }

    @Test
    fun `unexpected deep nesting is rejected before recursive parser`() {
        val deeplyNested = "{\"status\":\"ok\",\"rows\":" + "[".repeat(5_000) +
            "\"text\"" + "]".repeat(5_000) + "}"
        rejected(CaptureIssue.INVALID_RESPONSE, JSONObject.quote(deeplyNested))
    }

    private fun callback(rows: List<List<String>>): String = responseWithRows(
        JSONArray().also { result -> rows.forEach { result.put(JSONArray(it)) } },
    )

    private fun responseWithRows(rows: Any): String = encoded(
        JSONObject().put("status", "ok").put("rows", rows),
    )

    private fun encoded(value: JSONObject): String = JSONObject.quote(value.toString())

    private fun rejected(issue: CaptureIssue, callback: String) {
        assertEquals(
            CaptureResult.Failure(issue),
            TimetableCaptureDecoder.decodeJavascriptResult(callback),
        )
    }
}
