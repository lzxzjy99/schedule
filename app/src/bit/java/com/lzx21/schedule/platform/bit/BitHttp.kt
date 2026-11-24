package com.lzx21.schedule.platform.bit

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpCookie
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class BitRoute { AUTO, CAMPUS, WEBVPN }

internal object BitEndpoints {
    const val SSO_ORIGIN = "https://sso.bit.edu.cn"
    const val WEBVPN_ORIGIN = "https://webvpn.bit.edu.cn"
    const val WEBVPN_CALLBACK = "$WEBVPN_ORIGIN/login?cas_login=true"
    const val JXZX_ORIGIN = "https://jxzxehall.bit.edu.cn"
    const val JXZX_APP_ORIGIN = "https://jxzxehallapp.bit.edu.cn"
    const val TIMETABLE_LANDING = "$JXZX_APP_ORIGIN/jwapp/sys/wdkbby/*default/index.do"
    const val TIMETABLE_APP_CONFIG = "/jwapp/sys/funauthapp/api/getAppConfig/wdkbby-5959167891382285.do"
    const val TIMETABLE_I18N = "/jwapp/i18n.do?appName=wdkbby&EMAP_LANG=zh"
    const val TIMETABLE_CURRENT_TERM = "/jwapp/sys/wdkbby/modules/jshkcb/dqxnxq.do"
    const val TIMETABLE_FIRST_DAY = "/jwapp/sys/wdkbby/wdkbByController/cxzkbrq.do"
    const val TIMETABLE_COURSES = "/jwapp/sys/wdkbby/modules/xskcb/cxxszhxqkb.do"
    const val CAMPUS_PROBE_HOST = "jwms.bit.edu.cn"

    val ALLOWED_HOSTS = setOf(
        "sso.bit.edu.cn",
        "webvpn.bit.edu.cn",
        "jxzxehall.bit.edu.cn",
        "jxzxehallapp.bit.edu.cn",
    )

    val WEBVPN_ROUTED_HOSTS = setOf(
        "jxzxehall.bit.edu.cn",
        "jxzxehallapp.bit.edu.cn",
    )

    fun jxzxAuthEntry(): String =
        "$JXZX_ORIGIN/auth-protocol-core/login?service=" + urlEncode(TIMETABLE_LANDING)

    fun allowed(uri: URI): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.rawUserInfo == null &&
            (uri.port == -1 || uri.port == 443) &&
            (host in ALLOWED_HOSTS || host.endsWith(".bit.edu.cn"))
    }

    fun isTrustedBitUrl(raw: String): Boolean = runCatching { allowed(URI(raw)) }.getOrDefault(false)

    fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun formEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

internal object BitWebVpnUrl {
    private const val VPN_KEY = "wrdvpnisthebest!"
    private const val VPN_IV = "wrdvpnisthebest!"
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    fun encodeHost(host: String): String {
        val keyBytes = VPN_KEY.toByteArray(Charsets.UTF_8)
        val ivBytes = VPN_IV.toByteArray(Charsets.UTF_8)
        val rawLength = host.length
        val padLength = (16 - rawLength % 16) % 16
        val padded = (host + "0".repeat(padLength)).toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"))

        val output = ByteArray(padded.size)
        var feedback = ivBytes.copyOf()
        var offset = 0
        while (offset < padded.size) {
            val keystream = cipher.doFinal(feedback)
            val nextBlock = ByteArray(16)
            for (index in 0 until 16) {
                val encrypted = (padded[offset + index].toInt() xor keystream[index].toInt()).toByte()
                nextBlock[index] = encrypted
                output[offset + index] = encrypted
            }
            feedback = nextBlock
            offset += 16
        }
        return ivBytes.toHex() + output.toHex().substring(0, rawLength * 2)
    }

    fun toWebVpn(originalUrl: String): String {
        val uri = runCatching { URI(originalUrl) }.getOrNull() ?: return originalUrl
        val scheme = uri.scheme?.lowercase() ?: return originalUrl
        val host = uri.host?.lowercase() ?: return originalUrl
        if (host == "webvpn.bit.edu.cn" || host.isEmpty()) return originalUrl
        val encoded = encodeHost(host)
        val path = uri.rawPath.orEmpty()
        return buildString {
            append(BitEndpoints.WEBVPN_ORIGIN)
            append('/').append(scheme).append('/').append(encoded).append(path)
            uri.rawQuery?.takeIf { it.isNotEmpty() }?.let { append('?').append(it) }
            uri.rawFragment?.takeIf { it.isNotEmpty() }?.let { append('#').append(it) }
        }
    }

    fun route(url: String, webVpn: Boolean): String {
        if (!webVpn) return url
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return url
        return if (host in BitEndpoints.WEBVPN_ROUTED_HOSTS) toWebVpn(url) else url
    }

    private fun ByteArray.toHex(): String = buildString(size * 2) {
        for (byte in this@toHex) {
            val value = byte.toInt() and 0xff
            append(HEX_CHARS[value ushr 4])
            append(HEX_CHARS[value and 0x0f])
        }
    }
}

internal data class BitHttpResponse(
    val status: Int,
    val url: URI,
    val contentType: String?,
    val location: String?,
    val bytes: ByteArray,
) {
    val isRedirect: Boolean get() = status in setOf(301, 302, 303, 307, 308)

    fun text(): String {
        val charset = contentType?.let {
            Regex("""charset\s*=\s*"?([\w-]+)""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)
        }
        return bytes.toString(if (charset == null) Charsets.UTF_8 else runCatching { Charset.forName(charset) }.getOrDefault(Charsets.UTF_8))
    }

    fun resolvedLocation(): URI? = location?.takeIf { it.isNotBlank() }?.let { runCatching { url.resolve(it) }.getOrNull() }
}

internal interface BitHttpTransport {
    suspend fun get(
        url: URI,
        headers: Map<String, String> = emptyMap(),
        followRedirects: Boolean = false,
    ): BitHttpResponse

    suspend fun postForm(
        url: URI,
        fields: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
        followRedirects: Boolean = false,
    ): BitHttpResponse

    suspend fun postRaw(
        url: URI,
        body: String,
        contentType: String = "application/json; charset=UTF-8",
        headers: Map<String, String> = emptyMap(),
        followRedirects: Boolean = false,
    ): BitHttpResponse

    fun cookieValue(name: String, host: String? = null): String?
    fun setCookie(name: String, value: String, domain: String)
    fun hasValidCookie(domain: String, names: Set<String>): Boolean
    fun clearCookies()
    suspend fun isCampusNetwork(): Boolean
}

internal class BitHttpClient(
    private val campusProbe: () -> Boolean = { probeCampusDns() },
) : BitHttpTransport {
    private val cookies = CookieManager(null, CookiePolicy.ACCEPT_ALL)

    override suspend fun get(url: URI, headers: Map<String, String>, followRedirects: Boolean): BitHttpResponse =
        execute("GET", url, null, null, headers, followRedirects)

    override suspend fun postForm(
        url: URI,
        fields: Map<String, String>,
        headers: Map<String, String>,
        followRedirects: Boolean,
    ): BitHttpResponse {
        val encoded = fields.entries.joinToString("&") {
            BitEndpoints.formEncode(it.key) + "=" + BitEndpoints.formEncode(it.value)
        }
        return execute("POST", url, encoded, "application/x-www-form-urlencoded; charset=UTF-8", headers, followRedirects)
    }

    override suspend fun postRaw(
        url: URI,
        body: String,
        contentType: String,
        headers: Map<String, String>,
        followRedirects: Boolean,
    ): BitHttpResponse = execute("POST", url, body, contentType, headers, followRedirects)

    override fun cookieValue(name: String, host: String?): String? {
        val targetHost = host?.lowercase()
        return cookies.cookieStore.cookies.firstOrNull { cookie ->
            !cookie.hasExpired() &&
                cookie.name == name &&
                cookie.value.isNotBlank() &&
                (targetHost == null || cookie.domain.orEmpty().trimStart('.').lowercase() == targetHost ||
                    targetHost.endsWith("." + cookie.domain.orEmpty().trimStart('.').lowercase()))
        }?.value
    }

    override fun setCookie(name: String, value: String, domain: String) {
        val cleanDomain = domain.trimStart('.').lowercase()
        val cookie = HttpCookie(name, value).apply {
            this.domain = cleanDomain
            path = "/"
            version = 0
        }
        cookies.cookieStore.add(URI("https://$cleanDomain/"), cookie)
    }

    override fun hasValidCookie(domain: String, names: Set<String>): Boolean {
        val cleanDomain = domain.trimStart('.').lowercase()
        return cookies.cookieStore.cookies.any { cookie ->
            !cookie.hasExpired() &&
                cookie.name in names &&
                cookie.value.isNotBlank() &&
                cookie.domain.orEmpty().trimStart('.').lowercase() == cleanDomain
        }
    }

    override fun clearCookies() {
        cookies.cookieStore.removeAll()
    }

    override suspend fun isCampusNetwork(): Boolean = withContext(Dispatchers.IO) {
        runCatching { campusProbe() }.getOrDefault(false)
    }

    private suspend fun execute(
        initialMethod: String,
        start: URI,
        initialBody: String?,
        contentType: String?,
        headers: Map<String, String>,
        followRedirects: Boolean,
    ): BitHttpResponse {
        var currentUrl = start
        var method = initialMethod
        var body = initialBody
        var bodyContentType = contentType
        repeat(MAX_REDIRECTS) {
            if (!BitEndpoints.allowed(currentUrl)) throw IOException("Blocked non-BIT URL: ${currentUrl.host}")
            val response = sendSingle(method, currentUrl, body, bodyContentType, headers)
            if (!followRedirects || !response.isRedirect) return response
            if (body != null && response.status !in setOf(302, 303)) {
                throw IOException("Refused redirect with POST body (${response.status})")
            }
            currentUrl = response.resolvedLocation() ?: throw IOException("Redirect missing Location header")
            method = "GET"
            body = null
            bodyContentType = null
        }
        throw IOException("Too many redirects")
    }

    private suspend fun sendSingle(
        method: String,
        url: URI,
        body: String?,
        contentType: String?,
        headers: Map<String, String>,
    ): BitHttpResponse = coroutineScope {
        val connection = url.toURL().openConnection() as HttpURLConnection
        val task = async(Dispatchers.IO) {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.useCaches = false
            connection.requestMethod = method
            DEFAULT_HEADERS.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            cookies.get(url, emptyMap()).forEach { (header, values) ->
                if (values.isNotEmpty()) connection.setRequestProperty(header, values.joinToString("; "))
            }
            if (body != null) {
                val payload = body.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                if (contentType != null) connection.setRequestProperty("Content-Type", contentType)
                connection.setFixedLengthStreamingMode(payload.size)
                try {
                    connection.outputStream.use { it.write(payload) }
                } finally {
                    payload.fill(0)
                }
            }
            val status = connection.responseCode
            cookies.put(url, connection.headerFields)
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input ->
                val buffer = ByteArray(8192)
                val out = ByteArrayOutputStream()
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (out.size() + read > MAX_RESPONSE_BYTES) throw IOException("Response exceeds size limit")
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } ?: ByteArray(0)
            BitHttpResponse(
                status = status,
                url = url,
                contentType = connection.contentType,
                location = connection.getHeaderField("Location"),
                bytes = bytes,
            )
        }
        try {
            task.await()
        } catch (cancelled: CancellationException) {
            connection.disconnect()
            task.cancel()
            throw cancelled
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36"
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 22_000
        private const val MAX_REDIRECTS = 12
        private const val MAX_RESPONSE_BYTES = 2_000_000

        val DEFAULT_HEADERS: Map<String, String> = mapOf(
            "User-Agent" to USER_AGENT,
            "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.7",
        )

        val AJAX_HEADERS: Map<String, String> = mapOf(
            "Accept" to "application/json, text/javascript, */*; q=0.01",
            "Cache-Control" to "no-cache",
            "Pragma" to "no-cache",
            "X-Requested-With" to "XMLHttpRequest",
        )

        val HTML_HEADERS: Map<String, String> = mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Upgrade-Insecure-Requests" to "1",
        )

        private fun probeCampusDns(host: String = BitEndpoints.CAMPUS_PROBE_HOST, timeoutMs: Long = 1_500L): Boolean =
            try {
                CompletableFuture.supplyAsync { InetAddress.getByName(host) }
                    .get(timeoutMs, TimeUnit.MILLISECONDS) != null
            } catch (_: Exception) {
                false
            }
    }
}
