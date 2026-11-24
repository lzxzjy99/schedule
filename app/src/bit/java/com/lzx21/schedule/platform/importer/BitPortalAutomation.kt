package com.lzx21.schedule.platform.importer

import android.os.Handler
import android.os.Looper
import com.lzx21.schedule.domain.importer.BitPagePolicy
import com.lzx21.schedule.domain.importer.TimetableSnapshot
import com.lzx21.schedule.platform.web.JavascriptReplyDecoder
import org.json.JSONObject

enum class AutoImportStatus { OPENING, WAITING_LOGIN, READING, PAUSED, STOPPED, FAILED, COMPLETE }

/** Browser boundary also lets tests drive slow pages, navigation and stale callbacks. */
internal interface AutomationBrowser {
    val url: String
    val loading: Boolean
    fun evaluate(script: String, callback: (String) -> Unit)
    fun navigate(url: String)
    fun read(callback: (CaptureResult) -> Unit)
}

/** One bounded attempt. Login waits and lifecycle pauses do not consume its time budget. */
internal class BitPortalAutomation(
    private val browser: AutomationBrowser,
    private val script: String,
    private val onStatus: (AutoImportStatus) -> Unit,
    private val onCapture: (CaptureResult) -> Unit,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private var active = false
    private var terminal = false
    private var generation = 0L
    private var pending = false
    private var pendingTicks = 0
    private var remaining = 80
    private var searchOpened = false
    private var searched = false
    private var appClicked = false
    private var recentWait = 0
    private var candidate: TimetableSnapshot? = null
    private var stableReads = 0
    private var status = AutoImportStatus.PAUSED
    private val poll = object : Runnable {
        override fun run() {
            if (!active || terminal) return
            handler.postDelayed(this, 750)
            tick()
        }
    }

    fun setActive(value: Boolean) {
        if (active == value) return
        active = value
        invalidate()
        if (!terminal) {
            if (active) handler.post(poll) else publish(AutoImportStatus.PAUSED)
        }
    }

    fun pageChanged() {
        invalidate()
        searchOpened = false; searched = false; appClicked = false; recentWait = 0
        // A user may finish portal navigation after the bounded attempt expired.
        // Reaching the exact timetable revives reading, while explicit stop and success stay final.
        if (terminal && status == AutoImportStatus.FAILED && BitPagePolicy.canExtract(browser.url)) {
            terminal = false
            remaining = 80
        }
        if (active && !terminal) handler.post(poll)
    }

    fun retry() {
        terminal = false
        remaining = 80
        pageChanged()
        if (!active) publish(AutoImportStatus.PAUSED)
    }

    fun stop(failed: Boolean = false) {
        terminal = true
        invalidate()
        publish(if (failed) AutoImportStatus.FAILED else AutoImportStatus.STOPPED)
    }

    fun release() { terminal = true; active = false; invalidate() }

    private fun invalidate() {
        generation++
        pending = false; pendingTicks = 0
        candidate = null; stableReads = 0
        handler.removeCallbacks(poll)
    }

    private fun publish(value: AutoImportStatus) {
        if (status != value) { status = value; onStatus(value) }
    }

    private fun tick() {
        val url = browser.url
        if (BitPagePolicy.canAssistLogin(url)) {
            publish(AutoImportStatus.WAITING_LOGIN)
            return
        }
        if (--remaining <= 0) { stop(failed = true); return }
        if (pending) {
            if (++pendingTicks >= 12) stop(failed = true)
            return
        }
        if (browser.loading) { publish(AutoImportStatus.OPENING); return }
        val page = generation
        if (BitPagePolicy.canExtract(url)) {
            pending = true; pendingTicks = 0
            publish(AutoImportStatus.READING)
            browser.read { result ->
                if (page != generation || !active || terminal) return@read
                pending = false
                if (result is CaptureResult.Success) {
                    stableReads = if (candidate == result.snapshot) stableReads + 1 else 1
                    candidate = result.snapshot
                    // A page-finished event can precede the asynchronous table rows.
                    if (stableReads < 3) return@read
                    terminal = true
                    invalidate()
                    publish(AutoImportStatus.COMPLETE)
                    onCapture(result)
                } else {
                    candidate = null; stableReads = 0
                    if ((result as CaptureResult.Failure).issue !in retryable) {
                        stop(failed = true)
                        onCapture(result)
                    }
                }
            }
        } else if (BitPagePolicy.canAutomatePortal(url)) {
            publish(AutoImportStatus.OPENING)
            pending = true; pendingTicks = 0
            val request = JSONObject().put("searchOpened", searchOpened).put("searched", searched)
                .put("appClicked", appClicked).put("search", recentWait++ >= 4)
            browser.evaluate("$script($request)") { response ->
                if (page != generation || !active || terminal || browser.url != url) return@evaluate
                pending = false
                val reply = JavascriptReplyDecoder.decodeObject(response, 20_000)
                when (reply?.optString("status")) {
                    "search_opened" -> { searchOpened = true; recentWait = 0 }
                    "searched" -> searched = true
                    "clicked" -> appClicked = true
                    "navigate" -> {
                        val target = reply.opt("url") as? String
                        if (target == null || target.length > 8000 || !BitPagePolicy.canNavigate(target)) stop(failed = true)
                        else { appClicked = true; browser.navigate(target) }
                    }
                    "wait" -> Unit
                    else -> stop(failed = true)
                }
            }
        } else publish(AutoImportStatus.OPENING)
    }

    private companion object {
        val retryable = setOf(CaptureIssue.UNSUPPORTED_LAYOUT, CaptureIssue.EMPTY,
            CaptureIssue.NAVIGATION_CHANGED, CaptureIssue.WRONG_PAGE)
    }
}
