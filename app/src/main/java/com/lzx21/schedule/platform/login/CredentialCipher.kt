package com.lzx21.schedule.platform.login

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class EncryptedCredentials(val iv: ByteArray, val ciphertext: ByteArray)

/** The Android adapter supplies a non-exportable Keystore key; JVM tests use disposable keys. */
class CredentialCipher(private val context: ByteArray = CONTEXT) {
    fun encrypt(plaintext: ByteArray, key: SecretKey): EncryptedCredentials {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(context)
        return EncryptedCredentials(cipher.iv, cipher.doFinal(plaintext))
    }

    fun decrypt(value: EncryptedCredentials, key: SecretKey): ByteArray {
        require(value.iv.size == 12)
        require(value.ciphertext.size >= 16)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, value.iv))
        cipher.updateAAD(context)
        return cipher.doFinal(value.ciphertext)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        val CONTEXT = "com.lzx21.schedule.bit-login.v1".toByteArray(Charsets.UTF_8)
    }
}
