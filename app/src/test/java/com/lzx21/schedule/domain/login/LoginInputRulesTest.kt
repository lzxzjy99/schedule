package com.lzx21.schedule.domain.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoginInputRulesTest {
    @Test fun `captcha validation distinguishes an empty code from an overlong code without modifying it`() {
        assertEquals(LoginInputIssue.CAPTCHA_REQUIRED, LoginInputRules.validateCode(" "))
        assertEquals(LoginInputIssue.TOO_LONG, LoginInputRules.validateCode("x".repeat(33)))
        assertNull(LoginInputRules.validateCode("x".repeat(32)))
        assertNull(LoginInputRules.validateCode("aB12"))
    }
    @Test
    fun `credentials keep character order and redact string output`() {
        val credentials = LoginCredentials("1234", "test-密钥-!\\\"")
        assertEquals("1234", credentials.account)
        assertEquals("test-密钥-!\\\"", credentials.password)
        assertEquals("LoginCredentials(redacted)", credentials.toString())
    }

    @Test
    fun `required fields and invalid account are rejected`() {
        assertEquals(LoginInputIssue.ACCOUNT_REQUIRED, LoginInputRules.validate("  ", "example"))
        assertEquals(LoginInputIssue.PASSWORD_REQUIRED, LoginInputRules.validate("student-test", ""))
        assertEquals(LoginInputIssue.INVALID_ACCOUNT, LoginInputRules.validate("test\nstudent", "example"))
    }

    @Test
    fun `exact length boundaries are accepted without trimming password`() {
        assertNull(LoginInputRules.validate("x".repeat(128), " ".repeat(1_024)))
        assertEquals(LoginInputIssue.TOO_LONG, LoginInputRules.validate("x".repeat(129), "example"))
        assertEquals(LoginInputIssue.TOO_LONG, LoginInputRules.validate("student-test", "x".repeat(1_025)))
    }
}
