package com.lzx21.schedule.platform.web

import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** Decodes evaluateJavascript's double-encoded object without unbounded recursion. */
object JavascriptReplyDecoder {
    fun decodeObject(callback: String, maxCallbackChars: Int, maxContentChars: Int = maxCallbackChars): JSONObject? {
        if (callback.length > maxCallbackChars || !callback.trimStart().startsWith('"')) return null
        return try {
            val content = parseValue(callback)
            if (content !is String || content.length > maxContentChars || !boundedNesting(content)) null
            else parseValue(content) as? JSONObject
        } catch (_: JSONException) {
            // Parser exceptions can contain private page content.
            null
        }
    }

    private fun parseValue(text: String): Any? {
        val tokener = JSONTokener(text)
        val value = tokener.nextValue()
        if (tokener.nextClean() != '\u0000') throw JSONException("Unexpected trailing data")
        return value
    }

    private fun boundedNesting(text: String): Boolean {
        var depth = 0
        var inString = false
        var escaped = false
        for (character in text) {
            if (inString) {
                when {
                    escaped -> escaped = false
                    character == '\\' -> escaped = true
                    character == '"' -> inString = false
                }
            } else {
                when (character) {
                    '"' -> inString = true
                    '{', '[' -> if (++depth > 3) return false
                    '}', ']' -> if (--depth < 0) return false
                }
            }
        }
        return depth == 0 && !inString
    }
}
