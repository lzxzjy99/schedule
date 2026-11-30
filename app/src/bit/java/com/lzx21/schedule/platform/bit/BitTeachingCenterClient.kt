package com.lzx21.schedule.platform.bit

import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.platform.refresh.SyncStage
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.time.LocalDate
import java.time.DayOfWeek
import java.util.UUID
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal class BitSyncException(val reason: BitAuthFailure, override val message: String) : IOException(message)

internal enum class BitChallengePhase { WEBVPN, TEACHING_CENTER }

internal data class BitPendingCaptcha(
    val phase: BitChallengePhase,
    val webVpn: Boolean,
    val username: String,
    val password: String,
    val settings: AppSettings,
    val challenge: BitCaptchaChallenge,
)

internal data class BitPendingSms(
    val phase: BitChallengePhase,
    val webVpn: Boolean,
    val username: String,
    val password: String,
    val settings: AppSettings,
    val challenge: BitSmsChallenge,
)

internal sealed interface BitSyncStep {
    data class Success(
        val plan: CourseImportPlan,
        val semesterLabels: List<String>,
        val usedWebVpn: Boolean,
    ) : BitSyncStep

    data class CaptchaRequired(val pending: BitPendingCaptcha) : BitSyncStep
    data class SmsRequired(val pending: BitPendingSms) : BitSyncStep
    data class Failed(val reason: BitAuthFailure, val message: String) : BitSyncStep
}

/**
 * Pure-HTTP BIT teaching center client supporting automatic Campus / WebVPN routing,
 * session reuse, and interactive graphic CAPTCHA / SMS 2FA handoff.
 */
internal class BitTeachingCenterClient(
    private val transport: BitHttpTransport = BitHttpClient(),
    private val sso: BitSsoClient = BitSsoClient(transport),
) {
    @Volatile private var activeWebVpn: Boolean? = null

    fun clearSession() {
        activeWebVpn = null
        transport.clearCookies()
    }

    /** Fast path: try fetching timetable directly if the in-memory cookie jar is still valid. */
    suspend fun tryFetchWithSession(settings: AppSettings, onStage: (SyncStage) -> Unit = {}): BitSyncStep? {
        val route = activeWebVpn ?: return null
        return try {
            onStage(SyncStage.READING)
            val parsed = fetchTimetable(settings, route)
            BitSyncStep.Success(parsed.plan, parsed.semesterLabels, route)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    suspend fun loginAndFetch(
        username: String,
        password: String,
        settings: AppSettings,
        route: BitRoute = BitRoute.AUTO,
        allowInteractiveChallenge: Boolean = false,
        onStage: (SyncStage) -> Unit = {},
    ): BitSyncStep {
        onStage(SyncStage.CONNECTING)
        val preferredWebVpn = when (route) {
            BitRoute.CAMPUS -> false
            BitRoute.WEBVPN -> true
            BitRoute.AUTO -> !transport.isCampusNetwork()
        }
        val first = runRoute(
            username = username,
            password = password,
            settings = settings,
            webVpn = preferredWebVpn,
            allowInteractiveChallenge = allowInteractiveChallenge,
            onStage = onStage,
        )
        if (route == BitRoute.AUTO && first is BitSyncStep.Failed && first.reason == BitAuthFailure.NETWORK) {
            transport.clearCookies()
            return runRoute(
                username = username,
                password = password,
                settings = settings,
                webVpn = !preferredWebVpn,
                allowInteractiveChallenge = allowInteractiveChallenge,
                onStage = onStage,
            )
        }
        return first
    }

    suspend fun refreshCaptcha(pending: BitPendingCaptcha): BitPendingCaptcha? {
        val refreshed = sso.refreshCaptcha(pending.challenge) ?: return null
        return pending.copy(challenge = refreshed)
    }

    suspend fun continueWithCaptcha(
        pending: BitPendingCaptcha,
        captchaCode: String,
        onStage: (SyncStage) -> Unit = {},
    ): BitSyncStep {
        onStage(SyncStage.LOGIN)
        return when (val auth = sso.submitCaptcha(pending.challenge, captchaCode)) {
            is BitAuthResult.Authenticated -> completeAfterAuth(
                phase = pending.phase,
                callbackUrl = auth.callbackUrl,
                webVpn = pending.webVpn,
                username = pending.username,
                password = pending.password,
                settings = pending.settings,
                onStage = onStage,
            )
            is BitAuthResult.CaptchaRequired -> BitSyncStep.CaptchaRequired(pending.copy(challenge = auth.challenge))
            is BitAuthResult.SmsRequired -> BitSyncStep.SmsRequired(
                BitPendingSms(pending.phase, pending.webVpn, pending.username, pending.password, pending.settings, auth.challenge),
            )
            is BitAuthResult.Failed -> BitSyncStep.Failed(auth.reason, auth.message)
        }
    }

    suspend fun continueWithSms(
        pending: BitPendingSms,
        smsCode: String,
        trustDevice: Boolean = true,
        onStage: (SyncStage) -> Unit = {},
    ): BitSyncStep {
        onStage(SyncStage.LOGIN)
        return when (val auth = sso.submitSmsCode(pending.challenge, smsCode, trustDevice)) {
            is BitAuthResult.Authenticated -> completeAfterAuth(
                phase = pending.phase,
                callbackUrl = auth.callbackUrl,
                webVpn = pending.webVpn,
                username = pending.username,
                password = pending.password,
                settings = pending.settings,
                onStage = onStage,
            )
            is BitAuthResult.CaptchaRequired -> BitSyncStep.CaptchaRequired(
                BitPendingCaptcha(pending.phase, pending.webVpn, pending.username, pending.password, pending.settings, auth.challenge),
            )
            is BitAuthResult.SmsRequired -> BitSyncStep.SmsRequired(pending.copy(challenge = auth.challenge))
            is BitAuthResult.Failed -> BitSyncStep.Failed(auth.reason, auth.message)
        }
    }

    private suspend fun runRoute(
        username: String,
        password: String,
        settings: AppSettings,
        webVpn: Boolean,
        allowInteractiveChallenge: Boolean,
        onStage: (SyncStage) -> Unit,
    ): BitSyncStep {
        return try {
            if (webVpn) {
                onStage(SyncStage.LOGIN)
                val fingerprint = UUID.randomUUID().toString().replace("-", "")
                val fpResp = transport.get(
                    URI("${BitEndpoints.WEBVPN_ORIGIN}/set-fingerprint?fingerprint=$fingerprint"),
                    headers = BitHttpClient.HTML_HEADERS,
                    followRedirects = false,
                )
                if (!fpResp.isRedirect && fpResp.status >= 500) {
                    return BitSyncStep.Failed(BitAuthFailure.NETWORK, "无法连接学校 WebVPN（HTTP ${fpResp.status}）")
                }
                when (val vpnAuth = sso.startPasswordLogin(username, password, BitEndpoints.WEBVPN_CALLBACK, allowInteractiveChallenge)) {
                    is BitAuthResult.Authenticated -> {
                        completeWebVpnCallback(vpnAuth.callbackUrl)
                    }
                    is BitAuthResult.CaptchaRequired -> return BitSyncStep.CaptchaRequired(
                        BitPendingCaptcha(BitChallengePhase.WEBVPN, true, username, password, settings, vpnAuth.challenge),
                    )
                    is BitAuthResult.SmsRequired -> return BitSyncStep.SmsRequired(
                        BitPendingSms(BitChallengePhase.WEBVPN, true, username, password, settings, vpnAuth.challenge),
                    )
                    is BitAuthResult.Failed -> return BitSyncStep.Failed(vpnAuth.reason, vpnAuth.message)
                }
            }
            authenticateTeachingCenter(username, password, settings, webVpn, allowInteractiveChallenge, onStage)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: BitSyncException) {
            BitSyncStep.Failed(failure.reason, failure.message)
        } catch (_: Exception) {
            BitSyncStep.Failed(BitAuthFailure.NETWORK, "连接学校教务服务失败，请检查网络或切换线路")
        }
    }

    private suspend fun completeAfterAuth(
        phase: BitChallengePhase,
        callbackUrl: String,
        webVpn: Boolean,
        username: String,
        password: String,
        settings: AppSettings,
        onStage: (SyncStage) -> Unit,
    ): BitSyncStep {
        return try {
            when (phase) {
                BitChallengePhase.WEBVPN -> {
                    completeWebVpnCallback(callbackUrl)
                    authenticateTeachingCenter(username, password, settings, webVpn = true, allowInteractiveChallenge = true, onStage = onStage)
                }
                BitChallengePhase.TEACHING_CENTER -> {
                    completeTeachingCenterCallback(callbackUrl, webVpn)
                    onStage(SyncStage.READING)
                    val parsed = fetchTimetable(settings, webVpn)
                    activeWebVpn = webVpn
                    BitSyncStep.Success(parsed.plan, parsed.semesterLabels, webVpn)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: BitSyncException) {
            BitSyncStep.Failed(failure.reason, failure.message)
        } catch (_: Exception) {
            BitSyncStep.Failed(BitAuthFailure.NETWORK, "完成学校认证跳转失败，请重试")
        }
    }

    private suspend fun completeWebVpnCallback(callbackUrl: String) {
        val resolved = URI(BitEndpoints.WEBVPN_ORIGIN).resolve(callbackUrl).toString()
        followBitRedirects(resolved, webVpn = false)
        if (!transport.hasValidCookie("webvpn.bit.edu.cn", WEBVPN_TICKET_COOKIES)) {
            throw BitSyncException(BitAuthFailure.PROTOCOL, "学校 WebVPN 会话建立失败")
        }
    }

    private suspend fun authenticateTeachingCenter(
        username: String,
        password: String,
        settings: AppSettings,
        webVpn: Boolean,
        allowInteractiveChallenge: Boolean,
        onStage: (SyncStage) -> Unit,
    ): BitSyncStep {
        onStage(SyncStage.LOGIN)
        val entryUrl = BitEndpoints.jxzxAuthEntry()
        val routedEntry = URI(BitWebVpnUrl.route(entryUrl, webVpn))
        val preflight = transport.get(routedEntry, headers = BitHttpClient.HTML_HEADERS, followRedirects = false)
        if (!preflight.isRedirect) {
            throw BitSyncException(BitAuthFailure.NETWORK, "教学中心未返回认证跳转（HTTP ${preflight.status}）")
        }
        val location = preflight.resolvedLocation()
            ?: throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心认证跳转缺少 Location")

        val serviceParam = location.rawQuery?.split('&')
            ?.firstOrNull { it.substringBefore('=') == "service" }
            ?.substringAfter('=')
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }

        if (serviceParam != null) {
            if (!BitEndpoints.isTrustedBitUrl(serviceParam)) {
                throw BitSyncException(BitAuthFailure.ACCESS_DENIED, "教学中心返回了非预期认证服务地址")
            }
            when (val auth = sso.startPasswordLogin(username, password, serviceParam, allowInteractiveChallenge)) {
                is BitAuthResult.Authenticated -> completeTeachingCenterCallback(auth.callbackUrl, webVpn)
                is BitAuthResult.CaptchaRequired -> return BitSyncStep.CaptchaRequired(
                    BitPendingCaptcha(BitChallengePhase.TEACHING_CENTER, webVpn, username, password, settings, auth.challenge),
                )
                is BitAuthResult.SmsRequired -> return BitSyncStep.SmsRequired(
                    BitPendingSms(BitChallengePhase.TEACHING_CENTER, webVpn, username, password, settings, auth.challenge),
                )
                is BitAuthResult.Failed -> return BitSyncStep.Failed(auth.reason, auth.message)
            }
        } else {
            // Existing teaching center session redirected directly toward landing app.
            followBitRedirects(location.toString(), webVpn)
        }

        onStage(SyncStage.READING)
        val parsed = fetchTimetable(settings, webVpn)
        activeWebVpn = webVpn
        return BitSyncStep.Success(parsed.plan, parsed.semesterLabels, webVpn)
    }

    private suspend fun completeTeachingCenterCallback(callbackUrl: String, webVpn: Boolean) {
        followBitRedirects(callbackUrl, webVpn)
        val landing = URI(BitWebVpnUrl.route(BitEndpoints.TIMETABLE_LANDING, webVpn))
        val page = transport.get(landing, headers = BitHttpClient.HTML_HEADERS, followRedirects = true)
        if (page.status !in 200..299 || isAuthBounce(page)) {
            throw BitSyncException(BitAuthFailure.ACCESS_DENIED, "教学中心未进入课表应用")
        }
        if ("/jwapp/sys/wdkbby" !in page.url.rawPath.orEmpty()) {
            throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心未跳转到课表模块")
        }
    }

    private suspend fun fetchTimetable(settings: AppSettings, webVpn: Boolean): BitParsedSchedule {
        val base = BitWebVpnUrl.route(BitEndpoints.JXZX_APP_ORIGIN, webVpn).trimEnd('/')
        prepareWdkbby(base)
        val expectedTerm = "${settings.academicYear}-${settings.academicYear + 1}-${settings.term}"
        val firstMonday = fetchFirstMonday(base, expectedTerm, settings.academicYear)
        val coursesResp = transport.postForm(
            URI(base + BitEndpoints.TIMETABLE_COURSES),
            fields = mapOf("XNXQDM" to expectedTerm),
            headers = BitHttpClient.AJAX_HEADERS,
            followRedirects = false,
        )
        validateTeachingCenterJsonResponse(coursesResp)
        val previous = settings.semester
        val official = previous.copy(weekOneMonday = firstMonday)
        val parsed = BitJsonCourseParser.parse(coursesResp.text(), official, expectedTerm)
        return if (official == previous) parsed else parsed.copy(plan = parsed.plan.copy(calendarBeforeSync = previous))
    }

    private suspend fun fetchFirstMonday(base: String, term: String, academicYear: Int): LocalDate {
        val query = JSONObject().put("XNXQDM", term).put("ZC", "1")
        val response = transport.postForm(URI(base + BitEndpoints.TIMETABLE_FIRST_DAY),
            fields = mapOf("requestParamStr" to query.toString()), headers = BitHttpClient.AJAX_HEADERS,
            followRedirects = false)
        validateTeachingCenterJsonResponse(response)
        val dates = JSONObject(response.text()).optJSONArray("data")
        val monday = dates?.let { array ->
            (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                .filter { it.optString("XQ") == "1" }.singleOrNull()
        }
        val date = monday?.optString("RQ")?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (date == null || date.dayOfWeek != DayOfWeek.MONDAY || date.year !in academicYear..(academicYear + 1)) {
            throw BitSyncException(BitAuthFailure.PROTOCOL, "教务系统未返回有效的第1周周一日期")
        }
        return date
    }

    private suspend fun prepareWdkbby(base: String) {
        for (path in listOf(
            "/jwapp/sys/wdkbby/*default/index.do",
            BitEndpoints.TIMETABLE_APP_CONFIG,
            BitEndpoints.TIMETABLE_I18N,
        )) {
            val resp = transport.get(URI(base + path), headers = BitHttpClient.HTML_HEADERS, followRedirects = true)
            if (resp.status !in 200..299 || isAuthBounce(resp)) {
                throw BitSyncException(BitAuthFailure.ACCESS_DENIED, "教学中心会话无效或已过期")
            }
        }
    }

    private fun validateTeachingCenterJsonResponse(response: BitHttpResponse) {
        if (response.isRedirect || isAuthBounce(response)) {
            throw BitSyncException(BitAuthFailure.ACCESS_DENIED, "教学中心会话已失效，请重新登录")
        }
        if (response.status !in 200..299) {
            throw BitSyncException(BitAuthFailure.NETWORK, "教学中心课表接口返回异常（HTTP ${response.status}）")
        }
        val text = response.text().trimStart()
        if (!text.startsWith("{")) {
            throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心未返回 JSON 课表数据")
        }
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心 JSON 解析失败")
        val code = obj.optString("code", "0")
        if (code.isNotEmpty() && code != "0") {
            throw BitSyncException(BitAuthFailure.PROTOCOL, "教学中心拒绝了课表查询（code=$code）")
        }
    }

    private suspend fun followBitRedirects(startUrl: String, webVpn: Boolean): BitHttpResponse {
        var current = BitWebVpnUrl.route(startUrl, webVpn)
        repeat(12) {
            val uri = runCatching { URI(current) }.getOrNull()
                ?: throw BitSyncException(BitAuthFailure.PROTOCOL, "学校认证返回了无效地址")
            if (!BitEndpoints.allowed(uri)) {
                throw BitSyncException(BitAuthFailure.ACCESS_DENIED, "已拦截非北理工域名的认证跳转")
            }
            val response = transport.get(uri, headers = BitHttpClient.HTML_HEADERS, followRedirects = false)
            if (!response.isRedirect) return response
            val next = response.resolvedLocation()?.toString()
                ?: throw BitSyncException(BitAuthFailure.PROTOCOL, "学校认证跳转缺少目标地址")
            current = BitWebVpnUrl.route(next, webVpn)
        }
        throw BitSyncException(BitAuthFailure.PROTOCOL, "学校认证跳转次数过多")
    }

    private fun isAuthBounce(response: BitHttpResponse): Boolean {
        val host = response.url.host?.lowercase().orEmpty()
        val path = response.url.rawPath.orEmpty()
        return host == "sso.bit.edu.cn" || "/cas/login" in path || "/auth-protocol-core/login" in path
    }

    companion object {
        private val WEBVPN_TICKET_COOKIES = setOf(
            "wengine_vpn_ticket",
            "wengine_vpn_ticketwebvpn_bit_edu_cn",
        )
    }
}
