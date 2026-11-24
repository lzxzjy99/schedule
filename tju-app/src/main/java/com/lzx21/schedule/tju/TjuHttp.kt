package com.lzx21.schedule.tju

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive

internal enum class TjuProblem { NETWORK, LOGIN_PAGE, CAPTCHA, REJECTED, ACCESS, SESSION, SEMESTER, FORMAT, STORAGE }
internal enum class TjuFormatPart(val code: String, val label: String) {
    STUDENT("TJU-01", "学生课表入口"),
    TABLE("TJU-02", "排课表格"),
    COURSE("TJU-03", "课程字段"),
    WEEKS("TJU-04", "上课周次"),
    SLOTS("TJU-05", "星期和节次"),
    LIMIT("TJU-06", "课表大小"),
    RULES("TJU-08", "解析规则"),
}
internal class TjuFailure(val problem: TjuProblem, val formatPart: TjuFormatPart? = null) : IOException(problem.name)
internal fun formatFailure(part: TjuFormatPart): Nothing = throw TjuFailure(TjuProblem.FORMAT, part)

internal object TjuEndpoints {
    private const val AUTH = "sso.tju.edu.cn"
    private const val SCHOOL = "classes.tju.edu.cn"
    val home = school("homeExt.action")
    val loginUrl = URI("https://$AUTH/cas/login?service=" + formEncode(home.toString()))
    fun school(action: String) = URI("https://$SCHOOL/eams/$action")
    fun allowed(uri: URI): Boolean =
        uri.scheme == "https" && (uri.port == -1 || uri.port == 443) &&
            uri.rawUserInfo == null && uri.rawFragment == null &&
            (uri.host == AUTH && uri.rawPath.startsWith("/cas/") ||
                uri.host == SCHOOL && (uri.rawPath == "/" || uri.rawPath.startsWith("/eams/")))

    fun login(uri: URI): Boolean = allowed(uri) && uri.host == AUTH && uri.rawPath == "/cas/login" &&
        (uri.rawQuery == null || uri.rawQuery == loginUrl.rawQuery)
    fun captcha(uri: URI): Boolean = allowed(uri) && uri.host == AUTH && uri.rawPath == "/cas/code"
    fun isSchool(uri: URI) = uri.host == SCHOOL
}

internal fun formEncode(value: String) = URLEncoder.encode(value, "UTF-8")

internal class TjuResponse(val url: URI, val type: String?, val bytes: ByteArray) {
    fun text(): String {
        val charset = type?.let { Regex("""charset\s*=\s*"?([\w-]+)""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        return bytes.toString(if (charset == null) Charsets.UTF_8 else runCatching { Charset.forName(charset) }.getOrDefault(Charsets.UTF_8))
    }
}

internal interface TjuTransport {
    suspend fun get(url: URI): TjuResponse
    suspend fun post(url: URI, fields: Map<String, String>): TjuResponse
}

/** Cookie jar belongs to one import flow. Only school HTTPS redirects are followed. */
internal class TjuHttp : TjuTransport {
    private val cookies = CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)
    override suspend fun get(url: URI) = follow(url, null)
    override suspend fun post(url: URI, fields: Map<String, String>) = follow(url, fields)

    private suspend fun follow(start: URI, fields: Map<String, String>?): TjuResponse {
        var url = start
        var payload = fields
        repeat(8) {
            if (!TjuEndpoints.allowed(url)) throw TjuFailure(TjuProblem.ACCESS)
            val (status, location, response) = fetch(url, payload)
            if (status !in setOf(301, 302, 303, 307, 308)) {
                if (status == 401 || status == 403) throw TjuFailure(TjuProblem.ACCESS)
                if (status !in 200..299) throw TjuFailure(TjuProblem.NETWORK)
                return response
            }
            // A form body may never be replayed after a redirect.
            if (payload != null && status !in setOf(302, 303)) throw TjuFailure(TjuProblem.ACCESS)
            url = location?.let(url::resolve) ?: throw TjuFailure(TjuProblem.ACCESS)
            payload = null
        }
        throw TjuFailure(TjuProblem.ACCESS)
    }

    private suspend fun fetch(url: URI, fields: Map<String, String>?) = coroutineScope {
        val connection = url.toURL().openConnection() as HttpURLConnection
        val pending = async(Dispatchers.IO) {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 20_000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            cookies.get(url, emptyMap()).forEach { (header, values) -> connection.setRequestProperty(header, values.joinToString("; ")) }
            if (fields != null) {
                val body = fields.entries.joinToString("&") { formEncode(it.key) + "=" + formEncode(it.value) }.toByteArray()
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                connection.setFixedLengthStreamingMode(body.size)
                try { connection.outputStream.use { it.write(body) } }
                finally { body.fill(0) }
            }
            val status = connection.responseCode
            cookies.put(url, connection.headerFields)
            val type = connection.contentType
            val bytes = if (status in 200..299) connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > 2_000_000) formatFailure(TjuFormatPart.LIMIT)
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } else ByteArray(0)
            Triple(status, connection.getHeaderField("Location"), TjuResponse(url, type, bytes))
        }
        try { pending.await() } finally { connection.disconnect() }
    }
}
