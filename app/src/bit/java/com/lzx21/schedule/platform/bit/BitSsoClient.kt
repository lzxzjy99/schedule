package com.lzx21.schedule.platform.bit

import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal enum class BitAuthFailure {
    INVALID_CREDENTIALS,
    CAPTCHA_INVALID,
    SMS_INVALID,
    NETWORK,
    PROTOCOL,
    ACCESS_DENIED,
}

internal data class BitLoginPage(
    val execution: String,
    val cryptoKey: String,
    val formAction: URI,
    val riskSystem: String,
    val targetSystem: String,
    val siteId: String,
)

internal data class BitSecondFactorPage(
    val execution: String,
    val formAction: URI,
    val userObjectId: String,
    val phone: String,
)

internal data class BitCaptchaChallenge(
    val username: String,
    val password: String,
    val serviceUrl: String,
    val page: BitLoginPage,
    val referer: String,
    val imageBytes: ByteArray,
    val captchaPayloadJson: String,
)

internal data class BitSmsChallenge(
    val username: String,
    val serviceUrl: String,
    val page: BitSecondFactorPage,
    val opaquePhone: String,
    val maskedPhone: String,
)

internal sealed interface BitAuthResult {
    data class Authenticated(val callbackUrl: String, val ticket: String?) : BitAuthResult
    data class CaptchaRequired(val challenge: BitCaptchaChallenge) : BitAuthResult
    data class SmsRequired(val challenge: BitSmsChallenge) : BitAuthResult
    data class Failed(val reason: BitAuthFailure, val message: String) : BitAuthResult
}

internal object BitSsoHtmlParser {
    private val formActionRegex = Regex("""<form\b[^>]*\baction\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    fun parseLoginPage(html: String, responseUrl: URI): Pair<BitLoginPage?, Pair<String, String>> {
        val execution = elementText(html, "login-page-flowkey")
        val cryptoKey = elementText(html, "login-croypto")
        val errorMsg = elementText(html, "login-error-msg")
        val errorCode = elementText(html, "login-error-code")
        val page = if (execution.isNotEmpty() && cryptoKey.isNotEmpty()) {
            BitLoginPage(
                execution = execution,
                cryptoKey = cryptoKey,
                formAction = resolveAction(responseUrl, html),
                riskSystem = elementText(html, "riskSystemSwitch"),
                targetSystem = elementText(html, "targetSystem"),
                siteId = elementText(html, "siteId"),
            )
        } else {
            null
        }
        return page to (errorMsg to errorCode)
    }

    fun parseSecondFactorPage(html: String, responseUrl: URI): BitSecondFactorPage? {
        val execution = elementText(html, "login-page-flowkey")
        val userObjectId = elementText(html, "user-object-id")
        val hasGatewayMarker = "secondSmsLoginForm" in html || "second-auth-tip" in html || "cas-gateway" in html
        if (execution.isEmpty() || userObjectId.isEmpty() || !hasGatewayMarker) return null
        return BitSecondFactorPage(
            execution = execution,
            formAction = resolveAction(responseUrl, html),
            userObjectId = userObjectId,
            phone = elementText(html, "phone-number"),
        )
    }

    internal fun elementText(html: String, id: String): String {
        val quoted = Regex.escape(id)
        val tagPattern = Regex(
            """<([a-zA-Z0-9]+)\b[^>]*\bid\s*=\s*["']$quoted["'][^>]*>([\s\S]*?)</\1\s*>""",
            RegexOption.IGNORE_CASE,
        )
        tagPattern.find(html)?.let { match ->
            val plain = match.groupValues[2].replace(Regex("""<[^>]+>"""), "").trim()
            if (plain.isNotEmpty()) return unescapeHtml(plain)
        }
        val inputValuePattern = Regex(
            """<input\b[^>]*\bid\s*=\s*["']$quoted["'][^>]*\bvalue\s*=\s*["']([^"']*)["'][^>]*>""",
            RegexOption.IGNORE_CASE,
        )
        inputValuePattern.find(html)?.let { match ->
            val value = match.groupValues[1].trim()
            if (value.isNotEmpty()) return unescapeHtml(value)
        }
        return ""
    }

    private fun resolveAction(responseUrl: URI, html: String): URI {
        val action = formActionRegex.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: "login"
        return responseUrl.resolve(unescapeHtml(action))
    }

    private fun unescapeHtml(raw: String): String = raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}

/** Pure-HTTP client for BIT SourceID CAS authentication with explicit captcha & SMS 2FA steps. */
internal class BitSsoClient(
    private val transport: BitHttpTransport,
    private val ssoOrigin: String = BitEndpoints.SSO_ORIGIN,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val casBase = "$ssoOrigin/cas"

    suspend fun startPasswordLogin(
        username: String,
        password: String,
        serviceUrl: String,
        allowInteractiveChallenge: Boolean,
    ): BitAuthResult {
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            return BitAuthResult.Failed(BitAuthFailure.INVALID_CREDENTIALS, "请输入账号和密码")
        }
        val loginUri = URI("$casBase/login?service=" + BitEndpoints.urlEncode(serviceUrl))
        val loaded = try {
            transport.get(loginUri, headers = BitHttpClient.HTML_HEADERS, followRedirects = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return BitAuthResult.Failed(BitAuthFailure.NETWORK, "无法连接学校统一身份认证服务")
        }

        // Reuse an already-authenticated CAS session if the server immediately issues a service ticket.
        extractTicketCallback(loaded, serviceUrl)?.let { (callback, ticket) ->
            return BitAuthResult.Authenticated(callback, ticket)
        }
        if (loaded.status !in 200..299) {
            return BitAuthResult.Failed(BitAuthFailure.NETWORK, "学校统一身份认证暂时不可用（HTTP ${loaded.status}）")
        }

        val html = loaded.text()
        val (page, _) = BitSsoHtmlParser.parseLoginPage(html, loaded.url)
        if (page == null) {
            return BitAuthResult.Failed(BitAuthFailure.PROTOCOL, "未能解析学校登录页面参数")
        }
        val referer = loaded.url.toString()

        val captchaResult = checkCaptcha(cleanUser, referer)
        if (captchaResult != null) {
            if (!allowInteractiveChallenge) {
                return BitAuthResult.Failed(BitAuthFailure.CAPTCHA_INVALID, "学校要求输入图形验证码")
            }
            val (imageBytes, payloadJson) = captchaResult
            return BitAuthResult.CaptchaRequired(
                BitCaptchaChallenge(
                    username = cleanUser,
                    password = password,
                    serviceUrl = serviceUrl,
                    page = page,
                    referer = referer,
                    imageBytes = imageBytes,
                    captchaPayloadJson = payloadJson,
                ),
            )
        }

        return submitPasswordForm(
            username = cleanUser,
            password = password,
            serviceUrl = serviceUrl,
            page = page,
            referer = referer,
            captchaCode = "",
            captchaPayloadJson = "{}",
            allowInteractiveChallenge = allowInteractiveChallenge,
        )
    }

    suspend fun refreshCaptcha(challenge: BitCaptchaChallenge): BitCaptchaChallenge? {
        val refreshed = checkCaptcha(challenge.username, challenge.referer) ?: return null
        return challenge.copy(imageBytes = refreshed.first, captchaPayloadJson = refreshed.second)
    }

    suspend fun submitCaptcha(challenge: BitCaptchaChallenge, captchaCode: String): BitAuthResult {
        val code = captchaCode.trim()
        if (code.isEmpty()) {
            return BitAuthResult.Failed(BitAuthFailure.CAPTCHA_INVALID, "请输入图形验证码")
        }
        return submitPasswordForm(
            username = challenge.username,
            password = challenge.password,
            serviceUrl = challenge.serviceUrl,
            page = challenge.page,
            referer = challenge.referer,
            captchaCode = code,
            captchaPayloadJson = challenge.captchaPayloadJson,
            allowInteractiveChallenge = true,
        )
    }

    suspend fun submitSmsCode(
        challenge: BitSmsChallenge,
        smsCode: String,
        trustDevice: Boolean = true,
    ): BitAuthResult {
        val code = smsCode.trim()
        if (code.isEmpty()) {
            return BitAuthResult.Failed(BitAuthFailure.SMS_INVALID, "请输入短信验证码")
        }
        return try {
            val checkUri = URI("$casBase/api/protected/sms/checkToken")
            val checkBody = JSONObject()
                .put("phone", challenge.opaquePhone)
                .put("token", code)
                .put("delete", false)
                .put("trustDevice", trustDevice)
                .toString()
            val checkResp = transport.postRaw(
                checkUri,
                body = checkBody,
                headers = protectedHeaders("$casBase/", includeOrigin = true),
            )
            val checkJson = runCatching { JSONObject(checkResp.text()) }.getOrNull()
            if (checkResp.status !in 200..299 || checkJson?.optInt("code", -1) != 200) {
                val msg = extractApiMessage(checkJson).ifBlank { "短信验证码错误或已失效" }
                return BitAuthResult.Failed(BitAuthFailure.SMS_INVALID, msg)
            }

            val form = linkedMapOf(
                "username" to challenge.username,
                "password" to code,
                "type" to "smsLogin",
                "_eventId" to "submit",
                "geolocation" to "",
                "execution" to challenge.page.execution,
                "captcha_code" to "",
                "trustDevice" to trustDevice.toString(),
            )
            val postResp = transport.postForm(
                challenge.page.formAction,
                fields = form,
                headers = mapOf("Referer" to "$casBase/", "Origin" to ssoOrigin),
                followRedirects = false,
            )
            evaluateLoginResponse(postResp, challenge.username, challenge.serviceUrl, allowInteractiveChallenge = false, defaultReject = "短信验证码错误或已失效")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            BitAuthResult.Failed(BitAuthFailure.NETWORK, "提交短信验证码时网络异常")
        }
    }

    private suspend fun submitPasswordForm(
        username: String,
        password: String,
        serviceUrl: String,
        page: BitLoginPage,
        referer: String,
        captchaCode: String,
        captchaPayloadJson: String,
        allowInteractiveChallenge: Boolean,
    ): BitAuthResult {
        return try {
            val form = linkedMapOf(
                "type" to "UsernamePassword",
                "_eventId" to "submit",
                "geolocation" to "",
                "execution" to page.execution,
                "username" to username,
                "croypto" to page.cryptoKey,
                "captcha_code" to captchaCode,
                "password" to BitSsoCrypto.encryptAesBase64(password, page.cryptoKey),
                "captcha_payload" to BitSsoCrypto.encryptAesBase64(captchaPayloadJson, page.cryptoKey),
            )
            if (page.riskSystem.equals("USTC", ignoreCase = true)) {
                val riskJson = fetchUstcRiskPayload(referer)
                form["risk_payload"] = BitSsoCrypto.encryptAesBase64(riskJson.toString(), page.cryptoKey)
                form["targetSystem"] = page.targetSystem.ifBlank { "sso" }
                form["siteId"] = page.siteId.ifBlank { "sourceId" }
                form["riskEngine"] = "true"
            }
            val response = transport.postForm(
                page.formAction,
                fields = form,
                headers = mapOf("Referer" to referer, "Origin" to ssoOrigin),
                followRedirects = false,
            )
            evaluateLoginResponse(response, username, serviceUrl, allowInteractiveChallenge, defaultReject = "用户名或密码错误")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            BitAuthResult.Failed(BitAuthFailure.NETWORK, "统一身份认证请求失败，请检查网络")
        }
    }

    private suspend fun evaluateLoginResponse(
        response: BitHttpResponse,
        username: String,
        serviceUrl: String,
        allowInteractiveChallenge: Boolean,
        defaultReject: String,
    ): BitAuthResult {
        extractTicketCallback(response, serviceUrl)?.let { (callback, ticket) ->
            return BitAuthResult.Authenticated(callback, ticket)
        }
        val body = response.text()
        val secondFactor = BitSsoHtmlParser.parseSecondFactorPage(body, response.url)
        if (secondFactor != null) {
            if (!allowInteractiveChallenge) {
                return BitAuthResult.Failed(BitAuthFailure.SMS_INVALID, "学校要求短信二次验证")
            }
            return triggerSecondFactorSms(username, serviceUrl, secondFactor)
        }

        val (returnedPage, errorPair) = BitSsoHtmlParser.parseLoginPage(body, response.url)
        val (errorMsg, errorCode) = errorPair
        val isLoginPath = response.url.rawPath.orEmpty().trimEnd('/').endsWith("/cas/login")
        val rejected = response.status in setOf(400, 401, 403) && isLoginPath
        val loginMarkup = returnedPage != null || (isLoginPath && listOf("login-page-flowkey", "normalLoginForm", "cas-gateway").any { it in body })
        if (rejected || loginMarkup) {
            val detail = errorMsg.ifBlank { defaultReject }
            val failure = when {
                "验证码" in detail || "CAPTCHA" in errorCode.uppercase() -> BitAuthFailure.CAPTCHA_INVALID
                else -> BitAuthFailure.INVALID_CREDENTIALS
            }
            return BitAuthResult.Failed(failure, detail)
        }
        if (response.status in 400..599) {
            return BitAuthResult.Failed(BitAuthFailure.NETWORK, "学校认证服务异常（HTTP ${response.status}）")
        }
        return BitAuthResult.Failed(BitAuthFailure.PROTOCOL, "学校未返回有效的认证票据")
    }

    private suspend fun triggerSecondFactorSms(
        username: String,
        serviceUrl: String,
        page: BitSecondFactorPage,
    ): BitAuthResult {
        val phoneLookup = try {
            val encrypted = BitSsoCrypto.encryptGatewayBody(JSONObject().put("userId", page.userObjectId))
            val resp = transport.postRaw(
                URI("$casBase/api/protected/sms/getPhoneNumberByUserId"),
                body = encrypted.body,
                headers = protectedHeaders("$casBase/", includeOrigin = true) + mapOf(
                    "hasCrypto" to "true",
                    "privateKey" to encrypted.encryptedKey,
                ),
            )
            if (resp.status !in 200..299 || resp.text().isBlank()) null
            else BitSsoCrypto.decryptGatewayResponse(resp.text(), encrypted.aesKey)?.optJSONObject("data")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val opaquePhone = phoneLookup?.optString("tel").orEmpty().ifBlank { page.phone }
        if (opaquePhone.isBlank()) {
            return BitAuthResult.Failed(BitAuthFailure.PROTOCOL, "未能获取二次验证绑定手机号")
        }
        val maskedPhone = phoneLookup?.optString("maskTel").orEmpty().ifBlank { "绑定手机" }

        val sendResp = try {
            transport.postRaw(
                URI("$casBase/api/protected/sms/publicNoToken/sendSmsCode"),
                body = JSONObject().put("phone", opaquePhone).put("businessNo", "0008").toString(),
                headers = protectedHeaders("$casBase/", includeOrigin = true),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return BitAuthResult.Failed(BitAuthFailure.NETWORK, "发送短信验证码失败")
        }
        val sendJson = runCatching { JSONObject(sendResp.text()) }.getOrNull()
        val sendCode = sendJson?.optInt("code", -1) ?: -1
        val sendMsg = extractApiMessage(sendJson)
        val alreadySent = "验证码" in sendMsg && "有效期内" in sendMsg && "重复发送" in sendMsg
        if (sendResp.status !in 200..299 || (sendCode != 200 && !alreadySent)) {
            return BitAuthResult.Failed(BitAuthFailure.SMS_INVALID, sendMsg.ifBlank { "发送短信验证码失败" })
        }
        return BitAuthResult.SmsRequired(
            BitSmsChallenge(
                username = username,
                serviceUrl = serviceUrl,
                page = page,
                opaquePhone = opaquePhone,
                maskedPhone = maskedPhone,
            ),
        )
    }

    private suspend fun checkCaptcha(username: String, referer: String): Pair<ByteArray, String>? {
        val encodedUser = BitEndpoints.urlEncode(username)
        val uri = URI("$casBase/api/protected/user/findCaptchaCount/$encodedUser?${nowMillis()}")
        val response = try {
            transport.get(uri, headers = protectedHeaders(referer, includeOrigin = false))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        if (response.status !in 200..299) return null
        val data = runCatching { JSONObject(response.text()).optJSONObject("data") }.getOrNull() ?: return null
        val invisible = data.opt("captchaInvisible")
        val required = when (invisible) {
            null, JSONObject.NULL -> false
            is Boolean -> invisible
            is Number -> invisible.toInt() != 0
            is String -> invisible.isNotEmpty() && !invisible.equals("false", ignoreCase = true) && invisible != "0"
            else -> true
        }
        if (!required) return null
        val captchaUrl = data.optString("captchaUrl").orEmpty()
        if (captchaUrl.isBlank()) return null
        val imageBytes = fetchCaptchaBytes(captchaUrl, referer) ?: return null
        val payload = data.optJSONObject("captchaPayload")?.toString() ?: "{}"
        return imageBytes to payload
    }

    private suspend fun fetchCaptchaBytes(rawUrl: String, referer: String): ByteArray? {
        if (rawUrl.startsWith("data:")) {
            val comma = rawUrl.indexOf(',')
            if (comma < 0) return null
            val meta = rawUrl.substring(0, comma)
            if (";base64" !in meta) return null
            return runCatching { Base64.getDecoder().decode(rawUrl.substring(comma + 1)) }.getOrNull()
        }
        val target = runCatching { URI("$casBase/").resolve(rawUrl) }.getOrNull() ?: return null
        return try {
            val resp = transport.get(target, headers = mapOf("Referer" to referer))
            if (resp.status in 200..299 && resp.bytes.isNotEmpty()) resp.bytes else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchUstcRiskPayload(referer: String): JSONObject {
        val host = URI(ssoOrigin).host ?: "sso.bit.edu.cn"
        val deviceCookie = transport.cookieValue("device", host) ?: run {
            val generated = BitSsoCrypto.sha256Hex(nowMillis().toString())
            transport.setCookie("device", generated, host)
            generated
        }
        val groupId = transport.cookieValue("riskSystemGroupId", host).orEmpty()
        val fp = BitSsoCrypto.buildRiskFingerprint(deviceCookie, BitHttpClient.USER_AGENT, groupId)
        return try {
            val resp = transport.postRaw(
                URI("$ssoOrigin/ustc-rba-front/fp"),
                body = fp.toString(),
                headers = mapOf("Referer" to referer, "Origin" to ssoOrigin),
            )
            val json = JSONObject(resp.text())
            val token = json.optString("responsetoken").ifBlank {
                json.optJSONObject("data")?.optString("responsetoken").orEmpty()
            }
            if (token.isNotBlank()) JSONObject().put("token", token).put("groupId", groupId)
            else JSONObject().put("error", true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            JSONObject().put("error", true)
        }
    }

    private fun protectedHeaders(referer: String, includeOrigin: Boolean): Map<String, String> = buildMap {
        put("Referer", referer)
        if (includeOrigin) put("Origin", ssoOrigin)
        putAll(BitSsoCrypto.protectedCsrfHeaders())
    }

    private fun extractTicketCallback(response: BitHttpResponse, serviceUrl: String): Pair<String, String?>? {
        val candidateUrls = buildList {
            response.resolvedLocation()?.let { add(it) }
            add(response.url)
        }
        for (uri in candidateUrls) {
            val ticket = uri.rawQuery?.split('&')
                ?.firstOrNull { it.startsWith("ticket=") }
                ?.substringAfter('=')
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            if (ticket != null) {
                val callback = response.resolvedLocation()?.toString()
                    ?: (serviceUrl + (if ('?' in serviceUrl) "&" else "?") + "ticket=" + BitEndpoints.urlEncode(ticket))
                return callback to ticket
            }
        }
        return null
    }

    private fun extractApiMessage(json: JSONObject?): String {
        if (json == null) return ""
        for (key in listOf("message", "msg", "errorMessage")) {
            json.optString(key).takeIf { it.isNotBlank() }?.let { return it }
        }
        val data = json.optJSONObject("data") ?: return ""
        for (key in listOf("message", "msg", "errorMessage")) {
            data.optString(key).takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }
}
