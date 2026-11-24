package com.lzx21.schedule.platform.ai

import com.lzx21.schedule.domain.messageimport.*
import java.net.HttpURLConnection
import java.net.URL
import java.io.IOException
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** One explicit request, no paid automatic retries; cancellation disconnects the socket. */
class DeepSeekMessageExtractor(private val key: suspend () -> String,
    private val open: () -> HttpURLConnection = { URL("https://api.deepseek.com/chat/completions").openConnection() as HttpURLConnection }
) : MessageExtractor {
    override suspend fun extract(input: MessageInput): List<EventSuggestion> {
        val token = key()
        return coroutineScope {
            val connection = open()
            val request = async(Dispatchers.IO) {
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 10000
                connection.readTimeout = 45000
                connection.instanceFollowRedirects = false
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Content-Type", "application/json")
                val body = JSONObject().put("model", "deepseek-flash").put("stream", false)
                    .put("thinking", JSONObject().put("type", "disabled"))
                    .put("max_tokens", 4096).put("response_format", JSONObject().put("type", "json_object"))
                    .put("messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", MessageJsonCodec.instructions))
                        .put(JSONObject().put("role", "user").put("content", MessageJsonCodec.payload(input).toString())))
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                when (connection.responseCode) {
                    200 -> Unit
                    401, 403 -> throw AiException(AiIssue.AUTH)
                    402, 429 -> throw AiException(AiIssue.RATE_LIMIT)
                    else -> throw AiException(AiIssue.NETWORK)
                }
                val bytes = connection.inputStream.use { stream ->
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(4096)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = stream.read(chunk)
                        if (count < 0) break
                        if (buffer.size() + count > 131072) throw AiException(AiIssue.RESPONSE)
                        buffer.write(chunk, 0, count)
                    }
                    buffer.toByteArray()
                }
                currentCoroutineContext().ensureActive()
                decodeEnvelope(bytes.toString(Charsets.UTF_8), input)
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                throw AiException(AiIssue.NETWORK)
            }
            }
            try { request.await() } finally { connection.disconnect() }
        }
    }
    companion object {
        fun decodeEnvelope(value: String, input: MessageInput): List<EventSuggestion> {
            try {
                val choice = JSONObject(value).getJSONArray("choices").getJSONObject(0)
                require(choice.getString("finish_reason") == "stop")
                val content = choice.getJSONObject("message").get("content") as? String ?: error("content")
                return MessageJsonCodec.decode(content, input)
            } catch (_: Exception) { throw AiException(AiIssue.RESPONSE) }
        }
    }
}
