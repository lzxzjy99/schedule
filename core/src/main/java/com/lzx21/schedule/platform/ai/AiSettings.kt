package com.lzx21.schedule.platform.ai

import android.content.Context
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.platform.login.CredentialCipher
import com.lzx21.schedule.platform.security.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class AiKeyState { EMPTY, SAVED, UNAVAILABLE }

class AiSettings(context: Context) {
    private val secret = EncryptedLocalSecret(context, "message-ai-v1.enc", "message-ai-v1",
        CredentialCipher("com.lzx21.schedule.message-ai.v1".toByteArray(Charsets.UTF_8)))
    private val preferences = context.getSharedPreferences("message-ai", Context.MODE_PRIVATE)
    val defaultDuration get() = preferences.getInt("duration", 45)
    suspend fun key(): String = when (val value = secret.load()) {
        is SecretRead.Saved -> value.value
        SecretRead.Empty -> throw AiException(AiIssue.KEY_REQUIRED)
        SecretRead.Unavailable -> throw AiException(AiIssue.KEY_UNAVAILABLE)
    }
    suspend fun keyState(): AiKeyState = when (secret.load()) {
        is SecretRead.Saved -> AiKeyState.SAVED
        SecretRead.Empty -> AiKeyState.EMPTY
        SecretRead.Unavailable -> AiKeyState.UNAVAILABLE
    }
    suspend fun configured(): Boolean = keyState() == AiKeyState.SAVED
    suspend fun save(key: String?, duration: Int): Boolean = withContext(Dispatchers.IO) {
        if (duration !in 1..1439) return@withContext false
        if (key != null && (key.isBlank() || key.length > 512 || key.any { it.isWhitespace() || it.isISOControl() })) return@withContext false
        if (key != null && !secret.save(key)) return@withContext false
        preferences.edit().putInt("duration", duration).commit()
    }
    suspend fun clearKey() = secret.clear()
}
