package com.lzx21.schedule.domain.importer

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/** Keeps login navigation and timetable extraction on the known BIT services. */
object BitPagePolicy {
    const val START_URL = "https://jxzxehall.bit.edu.cn/new/index.html?browser=no"
    const val TIMETABLE_URL = "https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/*default/index.do#/xskcb"
    const val LOGIN_ORIGIN = "https://sso.bit.edu.cn"
    const val LOGIN_PATH = "/cas/login"

    private val allowedHosts = setOf(
        "sso.bit.edu.cn",
        "jxzxehall.bit.edu.cn",
        "jxzxehallapp.bit.edu.cn",
    )

    fun canNavigate(url: String): Boolean = allowedUri(url) != null

    fun canAutomatePortal(url: String): Boolean {
        val uri = allowedUri(url) ?: return false
        return uri.host.equals("jxzxehall.bit.edu.cn", ignoreCase = true) &&
            uri.rawPath in setOf("/new/index.html", "/new/indexShell.html", "/new/thirdAppIndexShell.html")
    }

    fun canAssistLogin(url: String): Boolean {
        val uri = allowedUri(url) ?: return false
        return uri.host.equals("sso.bit.edu.cn", ignoreCase = true) && uri.rawPath == LOGIN_PATH
    }

    fun canExtract(url: String): Boolean {
        val uri = allowedUri(url) ?: return false
        return uri.host.equals("jxzxehallapp.bit.edu.cn", ignoreCase = true) &&
            uri.rawPath == "/jwapp/sys/wdkbby/*default/index.do" &&
            uri.rawFragment?.substringBefore('?') == "/xskcb"
    }

    /** Returns only an approved hostname; session-bearing URL components never escape here. */
    fun displayHost(url: String): String? = allowedUri(url)?.host?.lowercase(Locale.ROOT)

    private fun allowedUri(url: String): URI? {
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.isOpaque) return null
        if (uri.rawUserInfo != null) return null

        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in allowedHosts) return null
        if (uri.port != -1 && uri.port != 443) return null

        // Also reject empty/ambiguous ports and authority spellings URI may otherwise accept.
        val authority = uri.rawAuthority ?: return null
        if (!authority.equals(host, ignoreCase = true) &&
            !authority.equals("$host:443", ignoreCase = true)
        ) return null

        // Match paths before decoding, so encoded separators cannot disguise another route.
        if (uri.rawPath?.contains('%') == true) return null
        return uri
    }
}
