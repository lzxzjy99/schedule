package com.lzx21.schedule.domain.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BitPagePolicyTest {
    private val timetableUrl =
        "https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/*default/index.do"

    @Test fun `portal automation is restricted to the verified portal and shell routes`() {
        listOf(BitPagePolicy.START_URL, "https://jxzxehall.bit.edu.cn/new/indexShell.html",
            "https://jxzxehall.bit.edu.cn/new/thirdAppIndexShell.html").forEach {
            assertTrue(it, BitPagePolicy.canAutomatePortal(it))
        }
        listOf("https://sso.bit.edu.cn/new/index.html", "https://jxzxehall.bit.edu.cn/new/%69ndex.html",
            "https://jxzxehall.bit.edu.cn/new/other/../index.html", "https://jxzxehall.bit.edu.cn/new/index.html/",
            "http://jxzxehall.bit.edu.cn/new/index.html", "$timetableUrl#/xskcb").forEach {
            assertFalse(it, BitPagePolicy.canAutomatePortal(it))
        }
    }

    @Test
    fun `login helper only runs on exact sso login route`() {
        listOf(
            "https://sso.bit.edu.cn/cas/login?service=example",
            "HTTPS://SSO.BIT.EDU.CN:443/cas/login",
        ).forEach { assertTrue(it, BitPagePolicy.canAssistLogin(it)) }
        listOf(
            "http://sso.bit.edu.cn/cas/login",
            "https://sso.bit.edu.cn:8443/cas/login",
            "https://user:example@sso.bit.edu.cn/cas/login",
            "https://sso.bit.edu.cn.evil.example/cas/login",
            "https://jxzxehall.bit.edu.cn/cas/login",
            "https://sso.bit.edu.cn/cas/login/",
            "https://sso.bit.edu.cn/cas/../cas/login",
            "https://sso.bit.edu.cn/cas/%6cogin",
            "https://sso.bit.edu.cn/cas/logout",
            "https://sso.bit.edu.cn/other#/cas/login",
        ).forEach { assertFalse(it, BitPagePolicy.canAssistLogin(it)) }
    }

    @Test
    fun `official entry and all three services allow navigation`() {
        val urls = listOf(
            BitPagePolicy.START_URL,
            "https://sso.bit.edu.cn/cas/login?service=https%3A%2F%2Fjxzxehall.bit.edu.cn",
            "https://jxzxehall.bit.edu.cn/",
            "$timetableUrl#/xskcb",
            "HTTPS://SSO.BIT.EDU.CN:443/cas/login",
            "https://sso.bit.edu.cn",
        )
        urls.forEach { assertTrue(it, BitPagePolicy.canNavigate(it)) }
    }

    @Test
    fun `untrusted schemes hosts credentials and ports are rejected`() {
        val urls = listOf(
            "http://sso.bit.edu.cn/cas/login",
            "javascript:alert(1)",
            "file:///jwapp/sys/wdkbby/*default/index.do",
            "//sso.bit.edu.cn/cas/login",
            "/cas/login",
            "https://bit.edu.cn/",
            "https://other.bit.edu.cn/",
            "https://sso.bit.edu.cn.evil.example/",
            "https://evil-sso.bit.edu.cn/",
            "https://sso.bit.edu.cn./",
            "https://sso%2ebit.edu.cn/",
            "https://sso.bit.edu.cn@evil.example/",
            "https://evil.example@sso.bit.edu.cn/",
            "https://user:secret@sso.bit.edu.cn/",
            "https://@sso.bit.edu.cn/",
            "https://sso.bit.edu.cn:80/",
            "https://sso.bit.edu.cn:8443/",
            "https://sso.bit.edu.cn:0/",
            "https://sso.bit.edu.cn:-1/",
            "https://sso.bit.edu.cn:/",
            "https://sso.bit.edu.cn:0443/",
            "https://sso.bit.edu.cn:abc/",
        )
        urls.forEach {
            assertFalse(it, BitPagePolicy.canNavigate(it))
            assertFalse(it, BitPagePolicy.canExtract(it))
            assertNull(it, BitPagePolicy.displayHost(it))
        }
    }

    @Test
    fun `malformed urls and encoded paths are rejected without throwing`() {
        val urls = listOf(
            "",
            " https://sso.bit.edu.cn/",
            "https://sso.bit.edu.cn/\n",
            "https://sso.bit.edu.cn\\@evil.example/",
            "https://sso.bit.edu.cn/%ZZ",
            "https://sso.bit.edu.cn/%2Fcas/login",
            "https://sso.bit.edu.cn/%63as/login",
            "https://sso.bit.edu.cn/%252Fcas/login",
            "https://sso.bit.edu.cn/?value=%",
            "https://[sso.bit.edu.cn/",
        )
        urls.forEach {
            assertFalse(it, BitPagePolicy.canNavigate(it))
            assertFalse(it, BitPagePolicy.canExtract(it))
            assertNull(it, BitPagePolicy.displayHost(it))
        }
    }

    @Test
    fun `only exact timetable path and student route allow extraction`() {
        val urls = listOf(
            "$timetableUrl#/xskcb",
            "$timetableUrl?sessionToken=private%2Bvalue&lang=zh#/xskcb",
            "$timetableUrl#/xskcb?week=8&value=%2F",
            "https://JXZXEHALLAPP.BIT.EDU.CN:443/jwapp/sys/wdkbby/*default/index.do#/xskcb",
        )
        urls.forEach { assertTrue(it, BitPagePolicy.canExtract(it)) }
    }

    @Test
    fun `other hosts paths and fragments cannot masquerade as timetable`() {
        val urls = listOf(
            "$timetableUrl",
            "$timetableUrl#/",
            "$timetableUrl#xskcb",
            "$timetableUrl#/xskcb/",
            "$timetableUrl#/xskcb-extra",
            "$timetableUrl#/XSKCB",
            "$timetableUrl#/%78skcb",
            "$timetableUrl#%2Fxskcb",
            "$timetableUrl?route=/xskcb",
            "$timetableUrl/#/xskcb",
            "$timetableUrl/../index.do#/xskcb",
            "https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/%2Adefault/index.do#/xskcb",
            "https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/*default%2Findex.do#/xskcb",
            "https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/other/../*default/index.do#/xskcb",
            "https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/*default/INDEX.do#/xskcb",
            "https://jxzxehall.bit.edu.cn/jwapp/sys/wdkbby/*default/index.do#/xskcb",
            "https://sso.bit.edu.cn/jwapp/sys/wdkbby/*default/index.do#/xskcb",
        )
        urls.forEach { assertFalse(it, BitPagePolicy.canExtract(it)) }
    }

    @Test
    fun `display host strips port path query fragment and normalizes case`() {
        val url = "https://JXZXEHALLAPP.BIT.EDU.CN:443/jwapp/sys/wdkbby/*default/index.do" +
            "?sessionToken=secret&gid_=private#/xskcb?studentId=private"
        assertEquals("jxzxehallapp.bit.edu.cn", BitPagePolicy.displayHost(url))
        assertEquals("sso.bit.edu.cn", BitPagePolicy.displayHost("https://sso.bit.edu.cn/"))
    }
}
