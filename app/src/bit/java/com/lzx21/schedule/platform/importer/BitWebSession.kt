package com.lzx21.schedule.platform.importer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import com.lzx21.schoolbrowser.EnginePage
import com.lzx21.schoolbrowser.EnginePageView
import com.lzx21.schedule.domain.importer.BitPagePolicy
import com.lzx21.schedule.domain.importer.SnapshotValidator
import com.lzx21.schedule.domain.login.LoginCredentials
import com.lzx21.schedule.platform.web.JavascriptReplyDecoder
import org.json.JSONObject

data class BitBrowserState(val host: String? = null, val loading: Boolean = true,
    val canRead: Boolean = false, val isLoginPage: Boolean = false)
enum class SchoolLoginState { REQUIRED, SUBMITTED, CAPTCHA, UNSUPPORTED }

/** One Gecko session; official page scripts own all authentication requests. */
class BitWebSession(
    private val onPageChanged: (BitBrowserState) -> Unit,
    private val onIssue: (CaptureIssue) -> Unit,
    private val onAutomaticCapture: (CaptureResult) -> Unit = {},
    private val onAutomationChanged: (AutoImportStatus) -> Unit = {},
    private val onLoginChanged: (SchoolLoginState) -> Unit = {},
    private val engineFactory: (Context, EnginePage.Policy, EnginePage.Listener) -> EnginePage =
        { context, policy, listener -> EnginePageView(context, policy, listener) },
) {
    private val handler = Handler(Looper.getMainLooper())
    private var engine: EnginePage? = null
    private var automation: BitPortalAutomation? = null
    private var active = false
    private var pageFailed = false
    private var credentials: LoginCredentials? = null
    private var attempted = false
    private var authBusy = false
    private var loginAttempt = 0L
    private var submittedTimeout: Runnable? = null
    private var loginState: SchoolLoginState? = null
    private val loginPoll = object : Runnable {
        override fun run() {
            if (!active || engine == null) return
            handler.postDelayed(this, 750)
            inspectLogin()
        }
    }
    fun create(context: Context, startUrl: String = BitPagePolicy.START_URL, headless: Boolean = false): View {
        require(BitPagePolicy.canNavigate(startUrl))
        val page = engineFactory(context, BitPagePolicy::canNavigate, object : EnginePage.Listener {
            override fun changed() { publish() }
            override fun failed() { pageFailed = true; automation?.stop(failed = true); onIssue(CaptureIssue.WEB_ERROR) }
        })
        engine = page
        automation = BitPortalAutomation(object : AutomationBrowser {
            override val url get() = page.url.orEmpty()
            override val loading get() = page.isLoading || !page.isBridgeReady || pageFailed
            override fun evaluate(script: String, callback: (String) -> Unit) {
                val argument = script.substringAfter("QINGKE_PORTAL(").removeSuffix(")")
                request("portal", JSONObject(argument), callback)
            }
            override fun navigate(url: String) { page.navigate(url) }
            override fun read(callback: (CaptureResult) -> Unit) = this@BitWebSession.read(callback)
        }, "QINGKE_PORTAL", onAutomationChanged, onAutomaticCapture).also { it.setActive(active) }
        page.setHeadless(headless)
        page.setActive(active)
        page.start(startUrl)
        return page.view
    }
    fun setCredentials(value: LoginCredentials?) {
        loginAttempt++; submittedTimeout?.let(handler::removeCallbacks)
        credentials = value; attempted = false; loginState = null
        inspectLogin()
    }
    private fun login(value: SchoolLoginState) {
        if (loginState != value) { loginState = value; onLoginChanged(value) }
    }
    private fun inspectLogin() {
        val page = engine ?: return
        if (!active || authBusy || page.isLoading || !page.isBridgeReady || !BitPagePolicy.canAssistLogin(page.url.orEmpty())) return
        val saved = credentials
        if (saved == null) { login(SchoolLoginState.REQUIRED); return }
        authBusy = true
        val generation = page.generation
        val attempt = loginAttempt
        val first = !attempted
        if (first) attempted = true
        val argument = JSONObject().put("action", if (first) "fill" else "inspect")
        if (first) argument.put("account", saved.account).put("password", saved.password)
        request("login", argument) { response ->
            authBusy = false
            if (generation != page.generation || !BitPagePolicy.canAssistLogin(page.url.orEmpty())) return@request
            when (JavascriptReplyDecoder.decodeObject(response, 4_000)?.optString("status")) {
                "submitted" -> {
                    login(SchoolLoginState.SUBMITTED)
                    submittedTimeout?.let(handler::removeCallbacks)
                    submittedTimeout = Runnable {
                        if (active && attempt == loginAttempt && page === engine &&
                            BitPagePolicy.canAssistLogin(page.url.orEmpty()) && loginState == SchoolLoginState.SUBMITTED)
                            login(SchoolLoginState.REQUIRED)
                    }.also { handler.postDelayed(it, 25_000) }
                }
                "captcha" -> login(SchoolLoginState.CAPTCHA)
                "ready" -> Unit // Never submit the same saved password repeatedly.
                else -> login(SchoolLoginState.UNSUPPORTED)
            }
        }
    }
    fun reload() { loginAttempt++; submittedTimeout?.let(handler::removeCallbacks); pageFailed = false; attempted = false; loginState = null; automation?.retry(); engine?.reload() }
    fun setAutomationActive(value: Boolean) {
        active = value; engine?.setActive(value); automation?.setActive(value)
        handler.removeCallbacks(loginPoll)
        if (value) {
            handler.post(loginPoll)
            if (loginState == SchoolLoginState.SUBMITTED) submittedTimeout?.let { handler.removeCallbacks(it); handler.postDelayed(it, 25_000) }
        } else submittedTimeout?.let(handler::removeCallbacks)
    }
    fun retryAutomation() { pageFailed = false; automation?.retry() }
    fun stopAutomation() { automation?.stop() }
    fun goBack(): Boolean {
        val page = engine ?: return false
        if (!page.canGoBack()) return false
        stopAutomation(); page.goBack(); return true
    }
    private fun request(operation: String, args: JSONObject = JSONObject(), callback: (String) -> Unit) {
        val page = engine ?: return callback("null")
        page.request(JSONObject().put("op", operation).put("args", args)) { result ->
            if (page === engine) callback(JSONObject.quote(result))
        }
    }
    fun readSemesterLabels(onResult: (List<String>?) -> Unit) {
        val page = engine ?: return onResult(null)
        if (!BitPagePolicy.canExtract(page.url.orEmpty())) return onResult(null)
        val generation = page.generation
        page.request(JSONObject().put("op", "semester").put("args", JSONObject())) { response ->
            if (page !== engine || generation != page.generation) { onResult(null); return@request }
            val labels = JavascriptReplyDecoder.decodeObject(JSONObject.quote(response), 20_000)?.optJSONArray("labels")
            onResult(if (labels == null || labels.length() > 40) null else
                (0 until labels.length()).mapNotNull { labels.opt(it) as? String }.takeIf {
                    it.size == labels.length() && it.all { text -> text.length <= 160 }
                })
        }
    }
    fun read(onResult: (CaptureResult) -> Unit) {
        val page = engine
        if (page == null || page.isLoading || pageFailed || !page.isBridgeReady || !BitPagePolicy.canExtract(page.url.orEmpty())) {
            onResult(CaptureResult.Failure(CaptureIssue.WRONG_PAGE)); return
        }
        val generation = page.generation
        var completed = false
        val timeout = Runnable { if (!completed) { completed = true; onResult(CaptureResult.Failure(
            if (page !== engine || generation != page.generation) CaptureIssue.NAVIGATION_CHANGED else CaptureIssue.TIMEOUT)) } }
        fun finish(result: CaptureResult) {
            if (completed) return
            completed = true
            handler.removeCallbacks(timeout)
            onResult(result)
        }
        handler.postDelayed(timeout, 6_000)
        val limits = JSONObject().put("maxRows", SnapshotValidator.MAX_ROWS).put("maxColumns", SnapshotValidator.MAX_COLUMNS)
            .put("maxCellChars", SnapshotValidator.MAX_CELL_CHARS).put("maxTextChars", SnapshotValidator.MAX_TEXT_CHARS)
            .put("weekdayLabels", JSONObject(SnapshotValidator.weekdayLabels))
        page.request(JSONObject().put("op", "read").put("args", limits)) { response ->
            if (completed) return@request
            if (page !== engine || generation != page.generation) {
                finish(CaptureResult.Failure(CaptureIssue.NAVIGATION_CHANGED)); return@request
            }
            when (val decoded = TimetableCaptureDecoder.decodeJavascriptResult(JSONObject.quote(response))) {
                is CaptureResult.Failure -> finish(decoded)
                is CaptureResult.Success -> readSemesterLabels { labels ->
                    finish(if (page !== engine || generation != page.generation) CaptureResult.Failure(CaptureIssue.NAVIGATION_CHANGED)
                        else CaptureResult.Success(decoded.snapshot, labels ?: emptyList()))
                }
            }
        }
    }
    fun release(view: View) {
        val page = engine ?: return
        if (page.view !== view) return
        engine = null; credentials = null
        automation?.release(); automation = null
        handler.removeCallbacksAndMessages(null); page.close()
    }
    private var lastNavigation = -1L
    private fun publish() {
        val page = engine ?: return
        if (page.generation != lastNavigation) {
            lastNavigation = page.generation
            pageFailed = false
            automation?.pageChanged()
        }
        val url = page.url.orEmpty()
        onPageChanged(BitBrowserState(BitPagePolicy.displayHost(url), page.isLoading,
            !page.isLoading && page.isBridgeReady && !pageFailed && BitPagePolicy.canExtract(url),
            !pageFailed && BitPagePolicy.canAssistLogin(url)))
    }
}
