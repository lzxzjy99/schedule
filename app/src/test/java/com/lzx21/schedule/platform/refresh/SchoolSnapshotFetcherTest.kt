package com.lzx21.schedule.platform.refresh

import android.content.Context
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schoolbrowser.EnginePage
import com.lzx21.schedule.courseSnapshot
import com.lzx21.schedule.courseText
import com.lzx21.schedule.domain.importer.BitPagePolicy
import com.lzx21.schedule.domain.login.*
import com.lzx21.schedule.platform.importer.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class SchoolSnapshotFetcherTest {
    private lateinit var engine: FakeEngine
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var credentials: CredentialsRead = CredentialsRead.Empty
    private val store = object : CredentialStore {
        override suspend fun load() = credentials
        override suspend fun save(credentials: LoginCredentials) = false
        override suspend fun clear() = true
    }
    private val stages = mutableListOf<SyncStage>()
    private var destination = BitPagePolicy.TIMETABLE_URL
    private var stalled = false
    private var holdLabels = false
    @Before fun setup() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun cleanup() { Dispatchers.resetMain() }
    private fun runner(): SchoolSnapshotFetcher {
        return SchoolSnapshotFetcher(context, store, sessionFactory = { page, issue, capture, status, login ->
            BitWebSession(page, issue, capture, status, login, engineFactory = { _, _, listener ->
                FakeEngine(listener).also { engine = it }
            })
        })
    }
    @Test fun `official login without new saved credentials immediately requires verification`() = runTest {
        destination = "https://sso.bit.edu.cn/cas/login"
        val job = async { runner().fetch(stages::add) }; runCurrent(); idle(1); runCurrent()
        assertEquals(SchoolFetch.LoginRequired, job.await())
        assertTrue(engine.closed)
        assertTrue(engine.wasHeadless)
        assertTrue(engine.requests.none { it.optString("op") == "login" })
    }
    @Test fun `one saved login submit can continue silently to a stable timetable and labels`() = runTest {
        destination = "https://sso.bit.edu.cn/cas/login"
        credentials = CredentialsRead.Saved(LoginCredentials("test-account", "test-only-secret"))
        val job = async { runner().fetch(stages::add) }; runCurrent(); idle(1); runCurrent()
        assertEquals(1, engine.requests.count { it.optString("op") == "login" && it.getJSONObject("args").optString("action") == "fill" })
        engine.location = BitPagePolicy.TIMETABLE_URL; engine.revision++; engine.listener.changed()
        idle(2250); runCurrent()
        val captured = job.await() as SchoolFetch.Captured
        assertEquals(listOf("2026-2027-1"), captured.semesterLabels)
        assertEquals(engine.requests.count { it.optString("op") == "read" },
            engine.requests.count { it.optString("op") == "semester" })
        assertTrue(engine.closed)
        assertTrue(SyncStage.LOGIN in stages)
    }
    @Test fun `captcha stops hidden sync without another credential submission`() = runTest {
        destination = "https://sso.bit.edu.cn/cas/login"
        credentials = CredentialsRead.Saved(LoginCredentials("test-account", "test-only-secret"))
        val job = async { runner().fetch(stages::add) }; runCurrent()
        engine.loginResult = "captcha"; idle(1); runCurrent()
        assertEquals(SchoolFetch.LoginRequired, job.await())
        assertEquals(1, engine.requests.count { it.optString("op") == "login" })
    }
    @Test fun `stalled engine has a finite deadline and releases resources`() = runTest {
        stalled = true
        val job = async { runner().fetch(stages::add) }; runCurrent(); idle(121000); runCurrent()
        assertEquals(SchoolFetch.Failed, job.await()); assertTrue(engine.closed)
    }
    @Test fun `cancellation closes the engine and cannot continue silently`() = runTest {
        stalled = true
        val job = async { runner().fetch(stages::add) }; runCurrent(); job.cancelAndJoin(); idle(1)
        assertTrue(engine.closed)
        val count = engine.requests.size; idle(121000)
        assertEquals(count, engine.requests.size)
    }
    @Test fun `saved password is not repeatedly submitted while school stays on login`() = runTest {
        destination = "https://sso.bit.edu.cn/cas/login"
        credentials = CredentialsRead.Saved(LoginCredentials("test-account", "test-only-secret"))
        val job = async { runner().fetch(stages::add) }; runCurrent(); idle(26000); runCurrent()
        assertEquals(SchoolFetch.LoginRequired, job.await())
        assertEquals(1, engine.requests.count { it.optString("op") == "login" && it.getJSONObject("args").optString("action") == "fill" })
    }
    private fun manualSession() = BitWebSession({}, {}, engineFactory = { _, _, listener ->
        FakeEngine(listener).also { engine = it }
    }).also { it.create(context) }

    @Test fun `manual capture waits for labels from the same page generation`() {
        holdLabels = true
        val session = manualSession()
        val replies = mutableListOf<CaptureResult>()
        session.read(replies::add)
        assertTrue(replies.isEmpty())
        engine.pendingLabels!!.receive("{\"labels\":[\"2026-2027-1\"]}")
        assertEquals(listOf("2026-2027-1"), (replies.single() as CaptureResult.Success).semesterLabels)
        idle(6_001)
        assertEquals(1, replies.size)
        session.release(engine.widget)
    }

    @Test fun `navigation during labels rejects the whole capture`() {
        holdLabels = true
        val session = manualSession()
        val replies = mutableListOf<CaptureResult>()
        session.read(replies::add)
        engine.revision++
        engine.pendingLabels!!.receive("{\"labels\":[\"2026-2027-1\"]}")
        assertEquals(CaptureResult.Failure(CaptureIssue.NAVIGATION_CHANGED), replies.single())
        session.release(engine.widget)
    }

    @Test fun `engine replacement during labels rejects the whole capture`() {
        holdLabels = true
        val session = manualSession()
        val replies = mutableListOf<CaptureResult>()
        session.read(replies::add)
        val old = engine
        session.release(old.widget)
        session.create(context)
        old.pendingLabels!!.receive("{\"labels\":[\"2026-2027-1\"]}")
        assertEquals(CaptureResult.Failure(CaptureIssue.NAVIGATION_CHANGED), replies.single())
        session.release(engine.widget)
    }

    @Test fun `label read shares the capture timeout and ignores late replies`() {
        holdLabels = true
        val session = manualSession()
        val replies = mutableListOf<CaptureResult>()
        session.read(replies::add)
        idle(6_001)
        assertEquals(CaptureResult.Failure(CaptureIssue.TIMEOUT), replies.single())
        engine.pendingLabels!!.receive("{\"labels\":[]}")
        assertEquals(1, replies.size)
        session.release(engine.widget)
    }
    private fun idle(millis: Long) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis)) }
    private inner class FakeEngine(val listener: EnginePage.Listener) : EnginePage {
        val widget = View(context)
        var location = destination
        var revision = 1L
        var closed = false
        var wasHeadless = false
        var loginResult = "submitted"
        var pendingLabels: EnginePage.Reply? = null
        val requests = mutableListOf<JSONObject>()
        override fun setHeadless(value: Boolean) { wasHeadless = value }
        override fun getView() = widget
        override fun getUrl() = location
        override fun getGeneration() = revision
        override fun isLoading() = stalled
        override fun isBridgeReady() = !stalled
        override fun canGoBack() = false
        override fun goBack() {}
        override fun reload() {}
        override fun navigate(target: String) { location = target; revision++; listener.changed() }
        override fun setActive(active: Boolean) {}
        override fun start(target: String) { listener.changed() }
        override fun close() { closed = true }
        override fun request(command: JSONObject, reply: EnginePage.Reply) {
            requests += command
            if (command.optString("op") == "semester" && holdLabels) { pendingLabels = reply; return }
            val args = command.optJSONObject("args")
            val result = when (command.optString("op")) {
                "login" -> JSONObject().put("status", if (args?.optString("action") == "fill") loginResult else "ready").toString()
                "read" -> JSONObject().put("status", "ok").put("rows", JSONArray(courseSnapshot(courseText()).rows)).toString()
                "semester" -> "{\"labels\":[\"2026-2027-1\"]}"
                else -> "{\"status\":\"wait\"}"
            }
            reply.receive(result)
        }
    }
}
