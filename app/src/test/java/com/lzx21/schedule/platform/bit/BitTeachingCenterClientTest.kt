package com.lzx21.schedule.platform.bit

import com.lzx21.schedule.domain.model.AppSettings
import java.io.IOException
import java.net.URI
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BitTeachingCenterClientTest {
    private val aesKey = Base64.getEncoder().encodeToString(ByteArray(16) { (it + 7).toByte() })
    private val loginHtml = """
        <html><body>
          <form id="normalLoginForm" action="login" method="post">
            <p id="login-page-flowkey">e1s1-flow</p>
            <p id="login-croypto">$aesKey</p>
            <p id="riskSystemSwitch">USTC</p>
            <p id="targetSystem">sso</p>
            <p id="siteId">sourceId</p>
          </form>
        </body></html>
    """.trimIndent()

    private val calendarJson = """{"data":[{"XQ":7,"RQ":"2026-09-13"},{"XQ":1,"RQ":"2026-09-07"}]}"""

    private val scheduleJson = """
        {
          "code": "0",
          "datas": {
            "cxxszhxqkb": {
              "rows": [
                {
                  "XNXQDM": "2026-2027-1",
                  "KCH": "CS101",
                  "KCM": "程序设计",
                  "KXH": "01",
                  "SKJS": "王老师",
                  "JASMC": "良乡校区理学楼B101",
                  "SKZC": "11111111",
                  "SKXQ": 2,
                  "KSJC": 1,
                  "JSJC": 2
                }
              ]
            }
          }
        }
    """.trimIndent()

    @Test fun `campus login authenticates fetches schedule and reuses session`() = runBlocking {
        val transport = FakeBitTransport(campus = true) { method, uri, form, _ ->
            when {
                uri.host == "jxzxehall.bit.edu.cn" && uri.rawPath == "/auth-protocol-core/login" ->
                    BitHttpResponse(302, uri, "text/html",
                        "https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn%2Fauth-protocol-core%2Fcallback",
                        ByteArray(0))
                method == "GET" && uri.host == "sso.bit.edu.cn" && uri.rawPath == "/cas/login" ->
                    BitHttpResponse(200, uri, "text/html", null, loginHtml.toByteArray())
                uri.rawPath.startsWith("/cas/api/protected/user/findCaptchaCount/") ->
                    BitHttpResponse(200, uri, "application/json", null, """{"code":200,"data":{"captchaInvisible":false}}""".toByteArray())
                uri.rawPath == "/ustc-rba-front/fp" ->
                    BitHttpResponse(200, uri, "application/json", null, """{"responsetoken":"risk-tok-1"}""".toByteArray())
                method == "POST" && uri.host == "sso.bit.edu.cn" && uri.rawPath == "/cas/login" -> {
                    assertEquals("student1", form?.get("username"))
                    assertEquals("true", form?.get("riskEngine"))
                    assertTrue(form?.get("password").orEmpty().isNotBlank())
                    assertNotEquals("secret", form?.get("password"))
                    BitHttpResponse(302, uri, "text/html",
                        "https://jxzxehall.bit.edu.cn/auth-protocol-core/callback?ticket=ST-123",
                        ByteArray(0))
                }
                uri.host == "jxzxehall.bit.edu.cn" && uri.rawPath == "/auth-protocol-core/callback" ->
                    BitHttpResponse(200, uri, "text/html", null, "ok".toByteArray())
                uri.host == "jxzxehallapp.bit.edu.cn" && uri.rawPath.endsWith(BitEndpoints.TIMETABLE_FIRST_DAY) -> {
                    assertEquals("POST", method)
                    val query = org.json.JSONObject(form?.get("requestParamStr") ?: error("Missing term query"))
                    assertEquals("2026-2027-1", query.getString("XNXQDM"))
                    assertEquals("1", query.getString("ZC"))
                    BitHttpResponse(200, uri, "application/json", null, calendarJson.toByteArray())
                }
                uri.host == "jxzxehallapp.bit.edu.cn" && uri.rawPath.endsWith("cxxszhxqkb.do") ->
                    BitHttpResponse(200, uri, "application/json", null, scheduleJson.toByteArray())
                uri.host == "jxzxehallapp.bit.edu.cn" ->
                    BitHttpResponse(200, uri, "text/html", null, "<html>wdkbby</html>".toByteArray())
                else -> error("Unexpected request: $method $uri")
            }
        }
        val client = BitTeachingCenterClient(transport)
        val result = client.loginAndFetch("student1", "secret", AppSettings(), BitRoute.AUTO, allowInteractiveChallenge = false)
        val success = result as BitSyncStep.Success
        assertFalse(success.usedWebVpn)
        assertEquals(java.time.LocalDate.of(2026, 9, 7), success.plan.semester.weekOneMonday)
        assertEquals(AppSettings().semester, success.plan.calendarBeforeSync)
        val occurrence = com.lzx21.schedule.domain.time.BitAcademicCalendar.occurrences(
            com.lzx21.schedule.domain.model.SavedTimetable(success.plan.semester, success.plan.courses, success.plan.meetings, 1), 1)
        assertEquals(java.time.LocalDate.of(2026, 9, 8), occurrence.single().start.toLocalDate())
        assertEquals(listOf("2026-2027-1"), success.semesterLabels)
        assertEquals("程序设计", success.plan.courses.single().name)

        val loginPostsBefore = transport.loginPostCount
        val reused = client.tryFetchWithSession(AppSettings()) as BitSyncStep.Success
        assertEquals("程序设计", reused.plan.courses.single().name)
        assertEquals(loginPostsBefore, transport.loginPostCount)
    }

    @Test fun `captcha challenge pauses interactive login and resumes after user code`() = runBlocking {
        val samplePng = byteArrayOf(1, 2, 3, 4)
        val b64Png = Base64.getEncoder().encodeToString(samplePng)
        var capturedCode: String? = null
        val transport = FakeBitTransport(campus = true) { method, uri, form, _ ->
            when {
                uri.host == "jxzxehall.bit.edu.cn" && uri.rawPath == "/auth-protocol-core/login" ->
                    BitHttpResponse(302, uri, "text/html",
                        "https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn%2Fauth-protocol-core%2Fcallback",
                        ByteArray(0))
                method == "GET" && uri.host == "sso.bit.edu.cn" && uri.rawPath == "/cas/login" ->
                    BitHttpResponse(200, uri, "text/html", null, loginHtml.toByteArray())
                uri.rawPath.startsWith("/cas/api/protected/user/findCaptchaCount/") ->
                    BitHttpResponse(200, uri, "application/json", null,
                        """{"code":200,"data":{"captchaInvisible":true,"captchaUrl":"data:image/png;base64,$b64Png","captchaPayload":{"id":"c1"}}}""".toByteArray())
                uri.rawPath == "/ustc-rba-front/fp" ->
                    BitHttpResponse(500, uri, "text/plain", null, "down".toByteArray())
                method == "POST" && uri.host == "sso.bit.edu.cn" && uri.rawPath == "/cas/login" -> {
                    capturedCode = form?.get("captcha_code")
                    BitHttpResponse(302, uri, "text/html",
                        "https://jxzxehall.bit.edu.cn/auth-protocol-core/callback?ticket=ST-cap",
                        ByteArray(0))
                }
                uri.host == "jxzxehall.bit.edu.cn" && uri.rawPath == "/auth-protocol-core/callback" ->
                    BitHttpResponse(200, uri, "text/html", null, "ok".toByteArray())
                uri.host == "jxzxehallapp.bit.edu.cn" && uri.rawPath.endsWith(BitEndpoints.TIMETABLE_FIRST_DAY) -> {
                    assertEquals("POST", method)
                    val query = org.json.JSONObject(form?.get("requestParamStr") ?: error("Missing term query"))
                    assertEquals("2026-2027-1", query.getString("XNXQDM"))
                    assertEquals("1", query.getString("ZC"))
                    BitHttpResponse(200, uri, "application/json", null, calendarJson.toByteArray())
                }
                uri.host == "jxzxehallapp.bit.edu.cn" && uri.rawPath.endsWith("cxxszhxqkb.do") ->
                    BitHttpResponse(200, uri, "application/json", null, scheduleJson.toByteArray())
                uri.host == "jxzxehallapp.bit.edu.cn" ->
                    BitHttpResponse(200, uri, "text/html", null, "ok".toByteArray())
                else -> error("Unexpected request: $method $uri")
            }
        }
        val client = BitTeachingCenterClient(transport)
        val paused = client.loginAndFetch("student1", "secret", AppSettings(), BitRoute.CAMPUS, allowInteractiveChallenge = true)
        val challenge = (paused as BitSyncStep.CaptchaRequired).pending
        assertArrayEquals(samplePng, challenge.challenge.imageBytes)

        val done = client.continueWithCaptcha(challenge, "ABCD") as BitSyncStep.Success
        assertEquals("ABCD", capturedCode)
        assertEquals(1, done.plan.courses.size)
    }

    @Test fun `auto route falls back to webvpn when campus host is unreachable`() = runBlocking {
        var sawWebVpn = false
        lateinit var transport: FakeBitTransport
        transport = FakeBitTransport(campus = true) { method, uri, _, _ ->
            when {
                uri.host == "jxzxehall.bit.edu.cn" -> throw IOException("campus unreachable")
                uri.host == "webvpn.bit.edu.cn" && uri.rawPath == "/set-fingerprint" ->
                    BitHttpResponse(302, uri, "text/html", "/login", ByteArray(0))
                method == "GET" && uri.host == "sso.bit.edu.cn" && uri.rawPath == "/cas/login" -> {
                    if (transport.hasCasTgc) {
                        val svc = uri.rawQuery.substringAfter("service=")
                        BitHttpResponse(302, uri, "text/html",
                            java.net.URLDecoder.decode(svc, "UTF-8") + "?ticket=ST-reused", ByteArray(0))
                    } else {
                        BitHttpResponse(200, uri, "text/html", null, loginHtml.toByteArray())
                    }
                }
                uri.rawPath.startsWith("/cas/api/protected/user/findCaptchaCount/") ->
                    BitHttpResponse(200, uri, "application/json", null, """{"code":200,"data":{"captchaInvisible":false}}""".toByteArray())
                uri.rawPath == "/ustc-rba-front/fp" ->
                    BitHttpResponse(200, uri, "application/json", null, """{"responsetoken":"tok"}""".toByteArray())
                method == "POST" && uri.host == "sso.bit.edu.cn" && uri.rawPath == "/cas/login" -> {
                    transport.hasCasTgc = true
                    BitHttpResponse(302, uri, "text/html",
                        "https://webvpn.bit.edu.cn/login?cas_login=true&ticket=ST-vpn", ByteArray(0))
                }
                uri.host == "webvpn.bit.edu.cn" && uri.rawPath == "/login" -> {
                    sawWebVpn = true
                    transport.setCookie("wengine_vpn_ticketwebvpn_bit_edu_cn", "vpn-session", "webvpn.bit.edu.cn")
                    BitHttpResponse(200, uri, "text/html", null, "ok".toByteArray())
                }
                uri.host == "webvpn.bit.edu.cn" && uri.rawPath.endsWith("/auth-protocol-core/login") ->
                    BitHttpResponse(302, uri, "text/html",
                        "https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn%2Fauth-protocol-core%2Fcallback",
                        ByteArray(0))
                uri.host == "webvpn.bit.edu.cn" && uri.rawPath.endsWith(BitEndpoints.TIMETABLE_FIRST_DAY) ->
                    BitHttpResponse(200, uri, "application/json", null, calendarJson.toByteArray())
                uri.host == "webvpn.bit.edu.cn" && uri.rawPath.endsWith("cxxszhxqkb.do") ->
                    BitHttpResponse(200, uri, "application/json", null, scheduleJson.toByteArray())
                uri.host == "webvpn.bit.edu.cn" ->
                    BitHttpResponse(200, uri, "text/html", null, "ok".toByteArray())
                else -> error("Unexpected request: $method $uri")
            }
        }
        val client = BitTeachingCenterClient(transport)
        val result = client.loginAndFetch("student1", "secret", AppSettings(), BitRoute.AUTO, allowInteractiveChallenge = false)
        val success = result as BitSyncStep.Success
        assertTrue(sawWebVpn)
        assertTrue(success.usedWebVpn)
        assertEquals("程序设计", success.plan.courses.single().name)
    }

    private class FakeBitTransport(
        private val campus: Boolean,
        private val handler: (String, URI, Map<String, String>?, String?) -> BitHttpResponse,
    ) : BitHttpTransport {
        private val cookies = linkedMapOf<Pair<String, String>, String>()
        var loginPostCount = 0
        var hasCasTgc = false

        override suspend fun get(url: URI, headers: Map<String, String>, followRedirects: Boolean): BitHttpResponse =
            handler("GET", url, null, null)

        override suspend fun postForm(url: URI, fields: Map<String, String>, headers: Map<String, String>, followRedirects: Boolean): BitHttpResponse {
            if (url.rawPath == "/cas/login") loginPostCount++
            return handler("POST", url, fields, null)
        }

        override suspend fun postRaw(url: URI, body: String, contentType: String, headers: Map<String, String>, followRedirects: Boolean): BitHttpResponse =
            handler("POST", url, null, body)

        override fun cookieValue(name: String, host: String?): String? =
            cookies.entries.firstOrNull { it.key.second == name && (host == null || it.key.first == host) }?.value

        override fun setCookie(name: String, value: String, domain: String) {
            cookies[domain to name] = value
        }

        override fun hasValidCookie(domain: String, names: Set<String>): Boolean =
            names.any { cookies[domain to it]?.isNotBlank() == true }

        override fun clearCookies() {
            cookies.clear()
            hasCasTgc = false
        }

        override suspend fun isCampusNetwork(): Boolean = campus
    }
}
