package com.lzx21.schedule.ui.importer

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lzx21.schedule.FakeSettingsRepository
import com.lzx21.schedule.FakeTimetableRepository
import com.lzx21.schedule.domain.login.CredentialStore
import com.lzx21.schedule.domain.login.CredentialsRead
import com.lzx21.schedule.domain.login.LoginCredentials
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.platform.bit.BitEndpoints
import com.lzx21.schedule.platform.bit.BitHttpResponse
import com.lzx21.schedule.platform.bit.BitHttpTransport
import com.lzx21.schedule.platform.bit.BitRoute
import com.lzx21.schedule.platform.bit.BitTeachingCenterClient
import com.lzx21.schedule.platform.refresh.TimetableRefresher
import java.net.URI
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SchoolVerificationViewModelTest {
    private val store = ViewModelStore()
    private val settings = FakeSettingsRepository()
    private val aesKey = Base64.getEncoder().encodeToString(ByteArray(16) { (it + 5).toByte() })
    private val loginHtml = """<form action="login"><p id="login-page-flowkey">flow-1</p><p id="login-croypto">$aesKey</p></form>"""
    private val scheduleJson = """
        {"code":"0","datas":{"cxxszhxqkb":{"rows":[
          {"XNXQDM":"2026-2027-1","KCH":"MTH10013","KCM":"数学分析","KXH":"01","SKJS":"教师甲","JASMC":"文萃楼F202","SKZC":"1111","SKXQ":1,"KSJC":3,"JSJC":4}
        ]}}}
    """.trimIndent()

    @Before fun setup() { Dispatchers.setMain(Dispatchers.Unconfined) }
    @After fun cleanup() { store.clear(); Dispatchers.resetMain() }

    @Test fun `unavailable saved login is surfaced explicitly`() = runBlocking {
        val unavailableCredentials = object : CredentialStore {
            override suspend fun load() = CredentialsRead.Unavailable
            override suspend fun save(credentials: LoginCredentials) = true
            override suspend fun clear() = true
        }
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val viewModel = ViewModelProvider(owner, viewModelFactory {
            initializer {
                SchoolVerificationViewModel(
                    settings,
                    unavailableCredentials,
                    TimetableRefresher(settings, FakeTimetableRepository(), { error("unused") }),
                )
            }
        })[SchoolVerificationViewModel::class.java]
        withTimeout(5_000) { while (!viewModel.ready) delay(10) }
        assertFalse(viewModel.hasSavedLogin)
        assertTrue(viewModel.savedLoginUnavailable)
    }

    @Test fun `interactive captcha flow completes login saves credentials and updates timetable`() = runBlocking {
        var savedCreds: LoginCredentials? = null
        val creds = object : CredentialStore {
            override suspend fun load() = CredentialsRead.Empty
            override suspend fun save(credentials: LoginCredentials): Boolean {
                savedCreds = credentials
                return true
            }
            override suspend fun clear() = true
        }
        val repo = FakeTimetableRepository()
        val refresher = TimetableRefresher(settings, repo, { error("unused") })
        val b64Png = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val transport = object : BitHttpTransport {
            override suspend fun get(url: URI, headers: Map<String, String>, followRedirects: Boolean): BitHttpResponse = when {
                url.host == "jxzxehall.bit.edu.cn" && url.rawPath == "/auth-protocol-core/login" ->
                    BitHttpResponse(302, url, "text/html",
                        "https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn%2Fauth-protocol-core%2Fcallback",
                        ByteArray(0))
                url.host == "sso.bit.edu.cn" && url.rawPath == "/cas/login" ->
                    BitHttpResponse(200, url, "text/html", null, loginHtml.toByteArray())
                url.rawPath.startsWith("/cas/api/protected/user/findCaptchaCount/") ->
                    BitHttpResponse(200, url, "application/json", null,
                        """{"code":200,"data":{"captchaInvisible":true,"captchaUrl":"data:image/png;base64,$b64Png"}}""".toByteArray())
                else -> BitHttpResponse(200, url, "text/html", null, "ok".toByteArray())
            }

            override suspend fun postForm(url: URI, fields: Map<String, String>, headers: Map<String, String>, followRedirects: Boolean): BitHttpResponse = when {
                url.host == "sso.bit.edu.cn" && url.rawPath == "/cas/login" ->
                    BitHttpResponse(302, url, "text/html", "https://jxzxehall.bit.edu.cn/auth-protocol-core/callback?ticket=ST-ok", ByteArray(0))
                url.host == "jxzxehallapp.bit.edu.cn" && url.rawPath.endsWith(BitEndpoints.TIMETABLE_FIRST_DAY) ->
                    BitHttpResponse(200, url, "application/json", null, """{"data":[{"XQ":1,"RQ":"2026-09-21"}]}""".toByteArray())
                url.host == "jxzxehallapp.bit.edu.cn" && url.rawPath.endsWith("cxxszhxqkb.do") ->
                    BitHttpResponse(200, url, "application/json", null, scheduleJson.toByteArray())
                else -> BitHttpResponse(404, url, "text/plain", null, ByteArray(0))
            }

            override suspend fun postRaw(url: URI, body: String, contentType: String, headers: Map<String, String>, followRedirects: Boolean) =
                BitHttpResponse(200, url, "application/json", null, "{}".toByteArray())

            override fun cookieValue(name: String, host: String?): String? = null
            override fun setCookie(name: String, value: String, domain: String) {}
            override fun hasValidCookie(domain: String, names: Set<String>): Boolean = false
            override fun clearCookies() {}
            override suspend fun isCampusNetwork(): Boolean = true
        }
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        val viewModel = ViewModelProvider(owner, viewModelFactory {
            initializer {
                SchoolVerificationViewModel(settings, creds, refresher, BitTeachingCenterClient(transport))
            }
        })[SchoolVerificationViewModel::class.java]
        withTimeout(5_000) { while (!viewModel.ready) delay(10) }
        viewModel.route = BitRoute.CAMPUS
        viewModel.loginWithInput("20260001", "secret-pw", rememberLogin = true)
        withTimeout(5_000) { while (viewModel.busy) delay(10) }

        assertNotNull(viewModel.captchaImage)
        assertNull(savedCreds)

        viewModel.submitCaptcha("XYZ1")
        withTimeout(5_000) { while (viewModel.busy) delay(10) }

        assertEquals(RefreshOutcome.UPDATED, viewModel.result)
        assertEquals(1, repo.saves)
        assertEquals("20260001", savedCreds?.account)
        assertEquals("secret-pw", savedCreds?.password)
        assertEquals(100, viewModel.progress.percent)
    }
}
