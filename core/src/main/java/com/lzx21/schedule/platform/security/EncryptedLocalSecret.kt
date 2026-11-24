package com.lzx21.schedule.platform.security

import com.lzx21.schedule.platform.login.CredentialCipher
import com.lzx21.schedule.platform.login.EncryptedCredentials

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

class EncryptedLocalSecret(context: Context, filename: String, private val alias: String,
    private val cipher: CredentialCipher = CredentialCipher()) {
    private val file = AtomicFile(File(context.noBackupFilesDir, filename))
    private val mutex = Mutex()

    suspend fun load(): SecretRead = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                // openRead first lets AtomicFile recover an interrupted write from its backup.
                val bytes = try {
                    file.openRead().use { input ->
                        require(file.baseFile.length() <= MAX_FILE_BYTES)
                        val buffer = ByteArray(MAX_FILE_BYTES.toInt() + 1)
                        var count = 0
                        while (count < buffer.size) {
                            val read = input.read(buffer, count, buffer.size - count)
                            if (read < 0) break
                            count += read
                        }
                        require(count <= MAX_FILE_BYTES)
                        buffer.copyOf(count)
                    }
                } catch (_: FileNotFoundException) {
                    return@runCatching SecretRead.Empty
                }
                val stored = JSONObject(bytes.toString(Charsets.UTF_8))
                require(stored.getInt("version") == 1)
                val encrypted = EncryptedCredentials(
                    Base64.decode(stored.getString("iv"), Base64.NO_WRAP),
                    Base64.decode(stored.getString("data"), Base64.NO_WRAP),
                )
                val key = existingKey() ?: return@runCatching SecretRead.Unavailable
                val plaintext = cipher.decrypt(encrypted, key)
                try {
                    SecretRead.Saved(plaintext.toString(Charsets.UTF_8))
                } finally {
                    plaintext.fill(0)
                }
            }.getOrDefault(SecretRead.Unavailable)
        }
    }

    suspend fun save(value: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (value.toByteArray(Charsets.UTF_8).size > 16000) return@withLock false
            runCatching {
                val plaintext = value.toByteArray(Charsets.UTF_8)
                val encrypted = try { encryptWithRecovery(plaintext) }
                    finally { plaintext.fill(0) }
                val bytes = JSONObject().put("version", 1)
                    .put("iv", Base64.encodeToString(encrypted.iv, Base64.NO_WRAP))
                    .put("data", Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP))
                    .toString().toByteArray(Charsets.UTF_8)
                val output = file.startWrite()
                try {
                    output.write(bytes)
                    file.finishWrite(output)
                } catch (failure: Exception) {
                    file.failWrite(output)
                    throw failure
                }
            }.isSuccess
        }
    }

    suspend fun clear(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                file.delete()
                runCatching { deleteKey() }
                check(!file.baseFile.exists())
            }.isSuccess
        }
    }

    private fun encryptWithRecovery(plaintext: ByteArray) =
        runCatching { existingKey() }.getOrNull()?.let { existing ->
            try {
                cipher.encrypt(plaintext, existing)
            } catch (_: java.security.GeneralSecurityException) {
                runCatching { deleteKey() }
                cipher.encrypt(plaintext, createKey())
            }
        } ?: cipher.encrypt(plaintext, createKey())

    private fun deleteKey() {
        val keys = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (keys.containsAlias(alias)) keys.deleteEntry(alias)
    }

    private fun existingKey(): SecretKey? = KeyStore.getInstance(KEYSTORE).run {
        load(null)
        getKey(alias, null) as? SecretKey
    }

    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val MAX_FILE_BYTES = 32_768L
    }
}

sealed interface SecretRead {
    data object Empty : SecretRead
    data object Unavailable : SecretRead
    data class Saved(val value: String) : SecretRead
}
