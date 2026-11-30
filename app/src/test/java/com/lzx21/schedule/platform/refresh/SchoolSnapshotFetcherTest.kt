package com.lzx21.schedule.platform.refresh

import com.lzx21.schedule.FakeSettingsRepository
import com.lzx21.schedule.domain.login.CredentialStore
import com.lzx21.schedule.domain.login.CredentialsRead
import com.lzx21.schedule.domain.login.LoginCredentials
import com.lzx21.schedule.platform.bit.BitEndpoints
import com.lzx21.schedule.platform.bit.BitHttpResponse
import com.lzx21.schedule.platform.bit.BitHttpTransport
import com.lzx21.schedule.platform.bit.BitTeachingCenterClient
import java.io.IOException
import java.net.URI
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SchoolSnapshotFetcherTest {
    private val settings = FakeSettingsRepository()
    private val aesKey = Base64.getEncoder().encodeToString(ByteArray(16) { (it + 3).toByte() })
    private val loginHtml = """
        <html><body><form action="login">
          <p id="login-page-flowkey">flow-1</p>
          <p id="login-croypto">$aesKey</p>
        </form></body></html>
    """.trimIndent()
    private val scheduleJson = """
        {"code":"0","datas":{"cxxszhxqkb":{"rows":[
          {"XNXQDM":"2026-2027-1","KCH":"MTH10013","KCM":"数学分析","KXH":"01","SKJS":"教师甲","JASMC":"文萃楼F202","SKZC":"1111","SKXQ":1,"KSJC":3,"JSJC":4}
        ]}}}
    """.trimIndent()

    private fun store(read: CredentialsRead) = object : CredentialStore {
        override suspend fun load() = read
        override suspend fun save(credentials: LoginCredentials) = true
        override suspend fun clear() = true
    }

    @Test fun `missing saved credentials immediately require login`() = runBlocking {
        val fetcher = SchoolSnapshotFetcher(settings, store(CredentialsRead.Empty))
        val stages = mutableListOf<SyncStage>()
        assertEquals(SchoolFetch.LoginRequired, fetcher.fetch(stages::add))
        assertEquals(listOf(SyncStage.PREPARING), stages)
    }

    @Test fun `silent fetch succeeds with saved credentials and returns parsed plan`() = runBlocking {
        val client = BitTeachingCenterClient(fakeTransport(captchaRequired = false, rejectPassword = false, failNetwork = false))
        val fetcher = SchoolSnapshotFetcher(settings, store(CredentialsRead.Saved(LoginCredentials("stu1", "pass1"))), client)
        val stages = mutableListOf<SyncStage>()
        val captured = fetcher.fetch(stages::add) as SchoolFetch.Captured
        assertEquals(listOf("2026-2027-1"), captured.semesterLabels)
        assertNotNull(captured.plan)
        assertEquals("数学分析", captured.plan!!.courses.single().name)
        assertTrue(SyncStage.LOGIN in stages)
        assertTrue(SyncStage.READING in stages)
    }

    @Test fun `captcha challenge during background fetch yields login required`() = runBlocking {
        val client = BitTeachingCenterClient(fakeTransport(captchaRequired = true, rejectPassword = false, failNetwork = false))
        val fetcher = SchoolSnapshotFetcher(settings, store(CredentialsRead.Saved(LoginCredentials("stu1", "pass1"))), client)
        assertEquals(SchoolFetch.LoginRequired, fetcher.fetch())
    }

    @Test fun `rejected password during background fetch yields login required`() = runBlocking {
        val client = BitTeachingCenterClient(fakeTransport(captchaRequired = false, rejectPassword = true, failNetwork = false))
        val fetcher = SchoolSnapshotFetcher(settings, store(CredentialsRead.Saved(LoginCredentials("stu1", "wrong"))), client)
        assertEquals(SchoolFetch.LoginRequired, fetcher.fetch())
    }

    @Test fun `network error yields failed rather than login required`() = runBlocking {
        val client = BitTeachingCenterClient(fakeTransport(captchaRequired = false, rejectPassword = false, failNetwork = true))
        val fetcher = SchoolSnapshotFetcher(settings, store(CredentialsRead.Saved(LoginCredentials("stu1", "pass1"))), client)
        assertEquals(SchoolFetch.Failed, fetcher.fetch())
    }

    private fun fakeTransport(captchaRequired: Boolean, rejectPassword: Boolean, failNetwork: Boolean): BitHttpTransport =
        object : BitHttpTransport {
            override suspend fun get(url: URI, headers: Map<String, String>, followRedirects: Boolean): BitHttpResponse {
                if (failNetwork) throw IOException("offline")
                return when {
                    url.host == "jxzxehall.bit.edu.cn" && url.rawPath == "/auth-protocol-core/login" ->
                        BitHttpResponse(302, url, "text/html",
                            "https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn%2Fauth-protocol-core%2Fcallback",
                            ByteArray(0))
                    url.host == "sso.bit.edu.cn" && url.rawPath == "/cas/login" ->
                        BitHttpResponse(200, url, "text/html", null, loginHtml.toByteArray())
                    url.rawPath.startsWith("/cas/api/protected/user/findCaptchaCount/") -> {
                        val b64 = Base64.getEncoder().encodeToString(byteArrayOf(9, 8, 7))
                        val body = if (captchaRequired) """{"code":200,"data":{"captchaInvisible":true,"captchaUrl":"data:image/png;base64,$b64"}}"""
                        else """{"code":200,"data":{"captchaInvisible":false}}"""
                        BitHttpResponse(200, url, "application/json", null, body.toByteArray())
                    }
                    url.host == "jxzxehall.bit.edu.cn" -> BitHttpResponse(200, url, "text/html", null, "ok".toByteArray())
                    url.host == "jxzxehallapp.bit.edu.cn" -> BitHttpResponse(200, url, "text/html", null, "ok".toByteArray())
                    else -> BitHttpResponse(404, url, "text/plain", null, ByteArray(0))
                }
            }

            override suspend fun postForm(url: URI, fields: Map<String, String>, headers: Map<String, String>, followRedirects: Boolean): BitHttpResponse {
                if (failNetwork) throw IOException("offline")
                return when {
                    url.host == "sso.bit.edu.cn" && url.rawPath == "/cas/login" ->
                        if (rejectPassword) BitHttpResponse(401, url, "text/html", null, """<p id="login-error-msg">用户名或密码错误</p>$loginHtml""".toByteArray())
                        else BitHttpResponse(302, url, "text/html", "https://jxzxehall.bit.edu.cn/auth-protocol-core/callback?ticket=ST-1", ByteArray(0))
                    url.host == "jxzxehallapp.bit.edu.cn" && url.rawPath.endsWith(BitEndpoints.TIMETABLE_FIRST_DAY) ->
                        BitHttpResponse(200, url, "application/json", null, """{"data":[{"XQ":1,"RQ":"2026-09-21"}]}""".toByteArray())
                    url.host == "jxzxehallapp.bit.edu.cn" && url.rawPath.endsWith("cxxszhxqkb.do") ->
                        BitHttpResponse(200, url, "application/json", null, scheduleJson.toByteArray())
                    else -> BitHttpResponse(404, url, "text/plain", null, ByteArray(0))
                }
            }

            override suspend fun postRaw(url: URI, body: String, contentType: String, headers: Map<String, String>, followRedirects: Boolean) =
                BitHttpResponse(200, url, "application/json", null, """{"responsetoken":"t"}""".toByteArray())

            override fun cookieValue(name: String, host: String?): String? = null
            override fun setCookie(name: String, value: String, domain: String) {}
            override fun hasValidCookie(domain: String, names: Set<String>): Boolean = false
            override fun clearCookies() {}
            override suspend fun isCampusNetwork(): Boolean = true
        }
}
