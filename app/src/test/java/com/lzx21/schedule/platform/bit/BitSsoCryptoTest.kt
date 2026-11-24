package com.lzx21.schedule.platform.bit

import java.net.URI
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BitSsoCryptoTest {
    @Test fun `webvpn host encoding matches official BIT teaching center routes`() {
        assertEquals(
            "77726476706e69737468656265737421faef5b842238695c72468ba58c1b26316e8e7f6f",
            BitWebVpnUrl.encodeHost("jxzxehall.bit.edu.cn"),
        )
        assertEquals(
            "77726476706e69737468656265737421faef5b842238695c720999bcd6572a216b231105adc27d",
            BitWebVpnUrl.encodeHost("jxzxehallapp.bit.edu.cn"),
        )
        assertEquals(
            "https://webvpn.bit.edu.cn/https/77726476706e69737468656265737421faef5b842238695c720999bcd6572a216b231105adc27d/jwapp/sys/wdkbby/*default/index.do",
            BitWebVpnUrl.toWebVpn(BitEndpoints.TIMETABLE_LANDING),
        )
    }

    @Test fun `aes encryption round trips and rejects invalid key sizes`() {
        val rawKey = ByteArray(16) { (it + 1).toByte() }
        val encodedKey = Base64.getEncoder().encodeToString(rawKey)
        val encrypted = BitSsoCrypto.encryptAesBase64("pass word 123!", encodedKey)
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(rawKey, "AES"))
        }
        assertEquals("pass word 123!", String(cipher.doFinal(Base64.getDecoder().decode(encrypted)), Charsets.UTF_8))
        assertThrows(IllegalArgumentException::class.java) {
            BitSsoCrypto.encryptAesBase64("abc", Base64.getEncoder().encodeToString(ByteArray(5)))
        }
    }

    @Test fun `csrf headers generate 32-char key and valid md5 digest`() {
        val headers = BitSsoCrypto.protectedCsrfHeaders(SecureRandom.getInstance("SHA1PRNG").apply { setSeed(42L) })
        val key = headers.getValue("Csrf-Key")
        val value = headers.getValue("Csrf-Value")
        assertEquals(32, key.length)
        assertTrue(key.all { it.isLetterOrDigit() })
        assertEquals(32, value.length)
        assertTrue(value.all { it in "0123456789abcdef" })
        assertEquals("zh_CN", headers["Sid-Language"])
    }

    @Test fun `gateway rsa and aes crypto round trips second factor payload and response`() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(pair.public.encoded) +
            "\n-----END PUBLIC KEY-----"
        val encrypted = BitSsoCrypto.encryptGatewayBody(JSONObject().put("userId", "u-123"), pem)
        val rsaDecrypt = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
            init(Cipher.DECRYPT_MODE, pair.private)
        }
        val recoveredAes = Base64.getDecoder().decode(rsaDecrypt.doFinal(Base64.getDecoder().decode(encrypted.encryptedKey)))
        assertArrayEquals(encrypted.aesKey, recoveredAes)

        val responseCipher = Cipher.getInstance("AES/ECB/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(recoveredAes, "AES"))
        }
        val innerJson = JSONObject().put("data", JSONObject().put("tel", "opaque-1").put("maskTel", "138****0000")).toString()
        val encryptedResponse = "\"" + Base64.getEncoder().encodeToString(responseCipher.doFinal(innerJson.toByteArray())) + "\""
        val decrypted = BitSsoCrypto.decryptGatewayResponse(encryptedResponse, encrypted.aesKey)
        assertEquals("opaque-1", decrypted?.getJSONObject("data")?.getString("tel"))
        assertEquals("138****0000", decrypted?.getJSONObject("data")?.getString("maskTel"))
    }

    @Test fun `endpoint allowlist permits only official BIT https origins`() {
        assertTrue(BitEndpoints.allowed(URI("https://sso.bit.edu.cn/cas/login")))
        assertTrue(BitEndpoints.allowed(URI("https://webvpn.bit.edu.cn/login?cas_login=true")))
        assertTrue(BitEndpoints.allowed(URI("https://jxzxehallapp.bit.edu.cn/jwapp/sys/wdkbby/modules/xskcb/cxxszhxqkb.do")))
        assertFalse(BitEndpoints.allowed(URI("http://sso.bit.edu.cn/cas/login")))
        assertFalse(BitEndpoints.allowed(URI("https://evil.example.com/cas/login")))
        assertFalse(BitEndpoints.allowed(URI("https://user:pass@sso.bit.edu.cn/cas/login")))
        assertFalse(BitEndpoints.allowed(URI("https://sso.bit.edu.cn:8443/cas/login")))
    }
}
