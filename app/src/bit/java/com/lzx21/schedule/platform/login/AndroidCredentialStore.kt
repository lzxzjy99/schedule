package com.lzx21.schedule.platform.login

import android.content.Context
import com.lzx21.schedule.domain.login.*
import com.lzx21.schedule.platform.security.*
import org.json.JSONObject

class AndroidCredentialStore(context: Context) : CredentialStore {
    private val secret = EncryptedLocalSecret(context, "bit-browser-login-v2.enc", "bit-browser-login-credentials-v2")
    override suspend fun load(): CredentialsRead = when (val value = secret.load()) {
        SecretRead.Empty -> CredentialsRead.Empty
        SecretRead.Unavailable -> CredentialsRead.Unavailable
        is SecretRead.Saved -> runCatching {
            val data = JSONObject(value.value)
            val credentials = LoginCredentials(data.getString("account"), data.getString("password"))
            require(LoginInputRules.validate(credentials.account, credentials.password) == null)
            CredentialsRead.Saved(credentials)
        }.getOrDefault(CredentialsRead.Unavailable)
    }
    override suspend fun save(credentials: LoginCredentials): Boolean {
        if (LoginInputRules.validate(credentials.account, credentials.password) != null) return false
        return secret.save(JSONObject().put("account", credentials.account).put("password", credentials.password).toString())
    }
    override suspend fun clear() = secret.clear()
}
