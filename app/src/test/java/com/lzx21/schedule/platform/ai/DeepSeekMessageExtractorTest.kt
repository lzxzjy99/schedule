package com.lzx21.schedule.platform.ai

import com.lzx21.schedule.domain.messageimport.*
import java.net.*
import java.io.*
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class DeepSeekMessageExtractorTest {
    private val input=MessageInput("明天三点讨论",LocalDate.of(2026,11,17))
    private class Connection(val status:Int=200, val blocked:Boolean=false):HttpURLConnection(URL("https://api.deepseek.com/chat/completions")) {
        val output=ByteArrayOutputStream()
        val entered=CountDownLatch(1); val released=CountDownLatch(1)
        var disconnected=false
        override fun connect() {}
        override fun usingProxy()=false
        override fun disconnect() { disconnected=true;released.countDown() }
        override fun getOutputStream()=output
        override fun getResponseCode():Int {
            entered.countDown()
            if(blocked) { check(released.await(5,TimeUnit.SECONDS)); throw IOException("cancelled test") }
            return status
        }
        override fun getInputStream()=ByteArrayInputStream("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"{\\\"events\\\":[]}\"}}]}".toByteArray())
    }
    @Test fun `payload sends selected text date json mode and no tools`()=runBlocking {
        val connection=Connection()
        val result=DeepSeekMessageExtractor({"synthetic-not-a-real-key"},{connection}).extract(input)
        assertTrue(result.isEmpty()); assertTrue(connection.disconnected)
        val body=JSONObject(connection.output.toString("UTF-8"))
        assertEquals("json_object",body.getJSONObject("response_format").getString("type"))
        assertEquals("deepseek-flash",body.getString("model")); assertFalse(body.has("tools"))
        assertEquals("disabled",body.getJSONObject("thinking").getString("type"))
        val selected=JSONObject(body.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals(input.text,selected.getString("text"));assertEquals(input.date.toString(),selected.getString("source_date"))
        assertFalse(connection.instanceFollowRedirects)
    }
    @Test fun `auth quota and service errors are explicit and requests are not retried`()=runBlocking {
        for((status,issue) in listOf(401 to AiIssue.AUTH,403 to AiIssue.AUTH,402 to AiIssue.RATE_LIMIT,429 to AiIssue.RATE_LIMIT,500 to AiIssue.NETWORK)) {
            var opened=0;val connection=Connection(status)
            try { DeepSeekMessageExtractor({"synthetic"},{opened++;connection}).extract(input);fail() }
            catch(e:AiException) { assertEquals(issue,e.issue) }
            assertEquals(1,opened);assertTrue(connection.disconnected)
        }
    }
    @Test fun `missing key never opens network`()=runBlocking {
        var opened=false
        try { DeepSeekMessageExtractor({throw AiException(AiIssue.KEY_REQUIRED)},{opened=true;Connection()}).extract(input);fail() }
        catch(e:AiException) { assertEquals(AiIssue.KEY_REQUIRED,e.issue) }
        assertFalse(opened)
    }
    @Test fun `cancellation disconnects a blocked real transport operation`()=runBlocking {
        val connection=Connection(blocked=true)
        val job=launch { DeepSeekMessageExtractor({"synthetic"},{connection}).extract(input) }
        withContext(Dispatchers.IO) { check(connection.entered.await(5,TimeUnit.SECONDS)) }
        withTimeout(3000) { job.cancelAndJoin() }
        assertTrue(connection.disconnected)
    }
}
