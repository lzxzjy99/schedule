package com.lzx21.schedule.platform.importer

import android.os.Looper
import com.lzx21.schedule.courseSnapshot
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.importer.BitPagePolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class BitPortalAutomationTest {
    private val browser = FakeBrowser()
    private val statuses = mutableListOf<AutoImportStatus>()
    private val captures = mutableListOf<CaptureResult>()
    private val automation = BitPortalAutomation(browser, "PORTAL", statuses::add, captures::add)
    @After fun cleanup() { automation.release() }
    private fun start() { automation.setActive(true); shadowOf(Looper.getMainLooper()).idle() }
    private fun advance(millis: Long) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis)) }
    private val success get() = CaptureResult.Success(courseSnapshot(courseText()))

    @Test fun `opens search waits for recents searches once then captures ready timetable exactly once`() {
        browser.respond = { request ->
            when {
                !request.getBoolean("searchOpened") -> reply("search_opened")
                !request.getBoolean("searched") && request.getBoolean("search") -> reply("searched")
                else -> reply("wait")
            }
        }
        start()
        advance(4_500)
        assertTrue(browser.requests.any { it.getBoolean("searched") })
        assertEquals(1, browser.requests.count { !it.getBoolean("searched") && it.getBoolean("search") })
        browser.respond = { reply("navigate", BitPagePolicy.TIMETABLE_URL) }
        advance(750)
        assertEquals(listOf(BitPagePolicy.TIMETABLE_URL), browser.navigations)
        browser.url = BitPagePolicy.TIMETABLE_URL
        automation.pageChanged()
        browser.result = CaptureResult.Failure(CaptureIssue.UNSUPPORTED_LAYOUT)
        advance(750)
        assertTrue(browser.reads >= 1)
        assertTrue(captures.isEmpty())
        browser.result = success
        advance(2_250)
        assertEquals(1, captures.size)
        assertEquals(AutoImportStatus.COMPLETE, statuses.last())
        val reads = browser.reads
        automation.setActive(false); automation.setActive(true); automation.pageChanged()
        advance(5_000)
        assertEquals(reads, browser.reads)
        assertEquals(1, captures.size)
    }

    @Test fun `manual login and captcha wait does not exhaust navigation budget or execute portal script`() {
        browser.url = "https://sso.bit.edu.cn/cas/login"
        start()
        advance(120_000)
        assertEquals(AutoImportStatus.WAITING_LOGIN, statuses.last())
        assertTrue(browser.requests.isEmpty())
        assertEquals(0, browser.reads)
        browser.url = BitPagePolicy.TIMETABLE_URL
        browser.result = success
        automation.pageChanged()
        advance(2_250)
        assertEquals(1, captures.size)
    }

    @Test fun `pausing invalidates outstanding script callback and resumes without hidden navigation`() {
        browser.delayScript = true
        start()
        val old = browser.scriptCallbacks.single()
        automation.setActive(false)
        old(reply("navigate", BitPagePolicy.TIMETABLE_URL))
        advance(120_000)
        assertTrue(browser.navigations.isEmpty())
        assertEquals(1, browser.requests.size)
        browser.delayScript = false
        automation.setActive(true)
        advance(750)
        assertTrue(browser.requests.size > 1)
        assertFalse(statuses.last() == AutoImportStatus.FAILED)
    }

    @Test fun `navigation and release reject stale captures`() {
        browser.url = BitPagePolicy.TIMETABLE_URL
        browser.delayRead = true
        start()
        val first = browser.readCallbacks.single()
        browser.url = BitPagePolicy.START_URL
        automation.pageChanged()
        first(success)
        assertTrue(captures.isEmpty())
        browser.url = BitPagePolicy.TIMETABLE_URL
        automation.pageChanged()
        advance(750)
        val latest = browser.readCallbacks.last()
        automation.release()
        latest(success)
        advance(10_000)
        assertTrue(captures.isEmpty())
    }

    @Test fun `manual stop blocks pending navigation until explicit retry`() {
        browser.delayScript = true
        start()
        val old = browser.scriptCallbacks.single()
        automation.stop()
        old(reply("navigate", BitPagePolicy.TIMETABLE_URL))
        automation.pageChanged()
        advance(10_000)
        assertEquals(AutoImportStatus.STOPPED, statuses.last())
        assertTrue(browser.navigations.isEmpty())
        assertEquals(1, browser.requests.size)
        browser.delayScript = false
        automation.retry()
        advance(750)
        assertTrue(browser.requests.size > 1)
    }

    @Test fun `missing DOM and loading pages time out instead of clicking forever`() {
        start()
        advance(61_000)
        assertEquals(AutoImportStatus.FAILED, statuses.last())
        val count = browser.requests.size
        advance(10_000)
        assertEquals(count, browser.requests.size)
        browser.loading = true
        automation.retry()
        advance(61_000)
        assertEquals(AutoImportStatus.FAILED, statuses.last())
        assertEquals(count, browser.requests.size)
    }

    @Test fun `unanswered javascript request stops within a bounded wait`() {
        browser.delayScript = true
        start()
        advance(10_000)
        assertEquals(AutoImportStatus.FAILED, statuses.last())
        assertEquals(1, browser.requests.size)
        browser.scriptCallbacks.single()(reply("navigate", BitPagePolicy.TIMETABLE_URL))
        assertTrue(browser.navigations.isEmpty())
    }

    @Test fun `native policy rejects untrusted navigation replies and malformed protocol`() {
        for (response in listOf(reply("navigate", "https://evil.example/"), reply("navigate", "javascript:alert(1)"),
            JSONObject.quote("{\"status\":\"navigate\",\"url\":42}"), "null", reply("unexpected"), reply("ambiguous"))) {
            browser.respond = { response }
            automation.retry()
            start()
            advance(750)
            assertEquals(AutoImportStatus.FAILED, statuses.last())
            assertTrue(browser.navigations.isEmpty())
            assertTrue(captures.isEmpty())
        }
    }

    @Test fun `login and other allowed pages never run portal actions or extract timetable`() {
        browser.url = "https://jxzxehall.bit.edu.cn/other"
        start()
        advance(2_000)
        assertTrue(browser.requests.isEmpty())
        assertEquals(0, browser.reads)
        browser.url = BitPagePolicy.TIMETABLE_URL
        browser.loading = true
        automation.pageChanged()
        advance(2_000)
        assertEquals(0, browser.reads)
    }

    @Test fun `fatal capture error ends attempt and returns error once`() {
        browser.url = BitPagePolicy.TIMETABLE_URL
        browser.result = CaptureResult.Failure(CaptureIssue.MULTIPLE_TABLES)
        start()
        advance(2_000)
        assertEquals(AutoImportStatus.FAILED, statuses.last())
        assertEquals(listOf(browser.result), captures)
        assertEquals(1, browser.reads)
    }

    @Test fun `app card is not clicked repeatedly while waiting for its official detail entry`() {
        browser.respond = { request -> if (request.getBoolean("appClicked")) reply("wait") else reply("clicked") }
        start()
        advance(3_000)
        assertFalse(browser.requests.first().getBoolean("appClicked"))
        assertTrue(browser.requests.drop(1).all { it.getBoolean("appClicked") })
    }

    @Test fun `changing rows must settle before preview and pause clears the stability check`() {
        browser.url = BitPagePolicy.TIMETABLE_URL
        browser.result = success
        start()
        advance(750)
        assertTrue(captures.isEmpty())
        browser.result = CaptureResult.Success(courseSnapshot(courseText(), "新增课程文字"))
        advance(750)
        assertTrue(captures.isEmpty())
        automation.setActive(false)
        automation.setActive(true)
        advance(750)
        assertTrue(captures.isEmpty())
        advance(750)
        assertEquals(listOf(browser.result), captures)
    }

    @Test fun `portal timeout resumes reading when user later reaches the exact timetable`() {
        browser.respond = { reply("wait") }
        start()
        advance(61_000)
        assertEquals(AutoImportStatus.FAILED, statuses.last())
        assertTrue(captures.isEmpty())
        browser.url = BitPagePolicy.TIMETABLE_URL
        browser.result = success
        automation.pageChanged()
        advance(2_250)
        assertEquals(1, captures.size)
        assertEquals(AutoImportStatus.COMPLETE, statuses.last())
    }

    @Test fun `manual stop is respected even if user later reaches the timetable`() {
        start()
        automation.stop()
        browser.url = BitPagePolicy.TIMETABLE_URL
        browser.result = success
        automation.pageChanged()
        advance(5_000)
        assertTrue(captures.isEmpty())
        assertEquals(AutoImportStatus.STOPPED, statuses.last())
    }

    private class FakeBrowser : AutomationBrowser {
        override var url = BitPagePolicy.START_URL
        override var loading = false
        val requests = mutableListOf<JSONObject>()
        val navigations = mutableListOf<String>()
        val scriptCallbacks = mutableListOf<(String) -> Unit>()
        val readCallbacks = mutableListOf<(CaptureResult) -> Unit>()
        var reads = 0
        var delayScript = false
        var delayRead = false
        var respond: (JSONObject) -> String = { reply("wait") }
        var result: CaptureResult = CaptureResult.Failure(CaptureIssue.EMPTY)
        override fun evaluate(script: String, callback: (String) -> Unit) {
            val request = JSONObject(script.removePrefix("PORTAL(").removeSuffix(")"))
            requests += request
            if (delayScript) scriptCallbacks += callback else callback(respond(request))
        }
        override fun navigate(url: String) { navigations += url }
        override fun read(callback: (CaptureResult) -> Unit) {
            reads++
            if (delayRead) readCallbacks += callback else callback(result)
        }
    }

    companion object {
        private fun reply(status: String, url: String? = null): String = JSONObject.quote(
            JSONObject().put("status", status).apply { if (url != null) put("url", url) }.toString())
    }
}
