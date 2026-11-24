package com.lzx21.schedule.domain.login

/** Deliberately not a data class: generated toString/copy methods would expose secrets. */
class LoginCredentials(val account: String, val password: String) {
    override fun toString() = "LoginCredentials(redacted)"
}

enum class LoginInputIssue { ACCOUNT_REQUIRED, PASSWORD_REQUIRED, TOO_LONG, INVALID_ACCOUNT, CAPTCHA_REQUIRED }

object LoginInputRules {
    const val MAX_ACCOUNT_CHARS = 128
    const val MAX_PASSWORD_CHARS = 1_024
    const val MAX_CAPTCHA_CHARS = 32

    fun validate(account: String, password: String): LoginInputIssue? = when {
        account.isBlank() -> LoginInputIssue.ACCOUNT_REQUIRED
        password.isEmpty() -> LoginInputIssue.PASSWORD_REQUIRED
        account.length > MAX_ACCOUNT_CHARS || password.length > MAX_PASSWORD_CHARS -> LoginInputIssue.TOO_LONG
        account.any { it.isISOControl() } -> LoginInputIssue.INVALID_ACCOUNT
        else -> null
    }

    fun validateCode(code: String): LoginInputIssue? = when {
        code.isBlank() -> LoginInputIssue.CAPTCHA_REQUIRED
        code.length > MAX_CAPTCHA_CHARS -> LoginInputIssue.TOO_LONG
        else -> null
    }
}

sealed interface CredentialsRead {
    class Saved(val credentials: LoginCredentials) : CredentialsRead
    data object Empty : CredentialsRead
    data object Unavailable : CredentialsRead
}

interface CredentialStore {
    suspend fun load(): CredentialsRead
    suspend fun save(credentials: LoginCredentials): Boolean
    suspend fun clear(): Boolean
}
