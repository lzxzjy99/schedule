package com.lzx21.schedule.platform.login

import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class CredentialCipherTest {
    private val cipher = CredentialCipher()
    private fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `round trip preserves utf8 bytes and each save uses a new iv`() {
        val secret = "{\"account\":\"student-test\",\"password\":\"  示例\\\"!  \"}".toByteArray()
        val key = key()
        val first = cipher.encrypt(secret, key)
        val second = cipher.encrypt(secret, key)
        assertArrayEquals(secret, cipher.decrypt(first, key))
        assertFalse(first.iv.contentEquals(second.iv))
        assertFalse(first.ciphertext.contentEquals(second.ciphertext))
        assertFalse(first.ciphertext.contentEquals(secret))
    }

    @Test
    fun `modified ciphertext and modified iv fail authentication`() {
        val key = key()
        val encrypted = cipher.encrypt("example-only".toByteArray(), key)
        val changed = encrypted.ciphertext.clone().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) {
            cipher.decrypt(EncryptedCredentials(encrypted.iv, changed), key)
        }
        val changedIv = encrypted.iv.clone().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) {
            cipher.decrypt(EncryptedCredentials(changedIv, encrypted.ciphertext), key)
        }
    }

    @Test
    fun `another key cannot decrypt saved content`() {
        val encrypted = cipher.encrypt("example-only".toByteArray(), key())
        assertThrows(AEADBadTagException::class.java) { cipher.decrypt(encrypted, key()) }
    }

    @Test
    fun `invalid envelope sizes fail before decryption`() {
        val key = key()
        assertThrows(IllegalArgumentException::class.java) { cipher.decrypt(EncryptedCredentials(ByteArray(11), ByteArray(16)), key) }
        assertThrows(IllegalArgumentException::class.java) { cipher.decrypt(EncryptedCredentials(ByteArray(12), ByteArray(15)), key) }
    }

    @Test fun `default scope decrypts legacy school data but AI scope cannot`() {
        val key = key()
        val oldCipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        oldCipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
        oldCipher.updateAAD("com.lzx21.schedule.bit-login.v1".toByteArray())
        val data = "example-only".toByteArray()
        val encrypted = EncryptedCredentials(oldCipher.iv, oldCipher.doFinal(data))
        assertArrayEquals(data, cipher.decrypt(encrypted, key))
        assertThrows(AEADBadTagException::class.java) {
            CredentialCipher("com.lzx21.schedule.message-ai.v1".toByteArray()).decrypt(encrypted, key)
        }
    }
}
