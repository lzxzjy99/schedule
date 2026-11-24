package com.lzx21.schedule.platform.bit

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

internal data class EncryptedGatewayPayload(
    val body: String,
    val encryptedKey: String,
    val aesKey: ByteArray,
)

/** Clean-room cryptography helpers for BIT SourceID CAS public endpoints. */
internal object BitSsoCrypto {
    private const val ALPHANUMERIC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val random = SecureRandom()

    // Public key embedded in sso.bit.edu.cn gateway client bundle for second-factor phone lookup.
    const val GATEWAY_PUBLIC_KEY_PEM = """-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAjVr1zKwohU3xA0afprWLSQvIymaSH/V27MedFc+CecXSnORIFMAp4uEIb4taDq/2X4eMeTI66Mu/rB5GKSFDbExF2Gu4NaO/CNDpf1gHMScUrIFCh4CDqzBnx17kclvezLkIK0T8FVa4cRsINvzjbnA6jUSMaf6Fm1n9wTAtW6QYBjssGOEtCj+c38PTBdFMmJbXp3brt1tEBesz6lb3Fjp76FGvDZ08xtYG8fxYPuiMwKU04eS+mcX/BunwgpU3zwekHYB+PWRIvq0lBry9Wms25sJE5T/RAv5fEuMLbBkfcZK3+7ivSZthTmPpr2Ap/ji70ZZ6u2jvR5VJq+LJHQIDAQAB
-----END PUBLIC KEY-----"""

    fun encryptAesBase64(plaintext: String, base64Key: String): String {
        val rawKey = Base64.getDecoder().decode(base64Key)
        require(rawKey.size in setOf(16, 24, 32)) { "Invalid AES key size" }
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"))
        }
        return Base64.getEncoder().encodeToString(cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8)))
    }

    fun protectedCsrfHeaders(rng: SecureRandom = random): Map<String, String> {
        val key = buildString(32) {
            repeat(32) { append(ALPHANUMERIC[rng.nextInt(ALPHANUMERIC.length)]) }
        }
        val encoded = Base64.getEncoder().encodeToString(key.toByteArray(Charsets.US_ASCII))
        val mid = encoded.length / 2
        val mixed = encoded.substring(0, mid) + encoded + encoded.substring(mid)
        return mapOf(
            "Csrf-Key" to key,
            "Csrf-Value" to digestHex("MD5", mixed.toByteArray(Charsets.US_ASCII)),
            "Sid-Language" to "zh_CN",
        )
    }

    fun encryptGatewayBody(
        payload: JSONObject,
        publicKeyPem: String = GATEWAY_PUBLIC_KEY_PEM,
        rng: SecureRandom = random,
    ): EncryptedGatewayPayload {
        val aesKey = ByteArray(16).also(rng::nextBytes)
        val aesCipher = Cipher.getInstance("AES/ECB/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"))
        }
        val encryptedBody = aesCipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8))

        val cleanedPem = publicKeyPem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("""\s+"""), "")
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(cleanedPem)))
        val rsaCipher = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
            init(Cipher.ENCRYPT_MODE, publicKey)
        }
        val encryptedKey = rsaCipher.doFinal(Base64.getEncoder().encode(aesKey))
        return EncryptedGatewayPayload(
            body = Base64.getEncoder().encodeToString(encryptedBody),
            encryptedKey = Base64.getEncoder().encodeToString(encryptedKey),
            aesKey = aesKey,
        )
    }

    fun decryptGatewayResponse(raw: String, aesKey: ByteArray): JSONObject? {
        require(aesKey.size in setOf(16, 24, 32)) { "Invalid AES key size" }
        var current = raw.trim()
        repeat(4) {
            if (current.startsWith("{")) {
                return runCatching { JSONObject(current) }.getOrNull()
            }
            if (current.startsWith("\"") && current.endsWith("\"")) {
                val unwrapped = runCatching { JSONArray("[$current]").getString(0) }.getOrNull()
                if (unwrapped != null && unwrapped != current) {
                    current = unwrapped.trim()
                    return@repeat
                }
            }
            val decrypted = runCatching {
                val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding").apply {
                    init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"))
                }
                String(cipher.doFinal(Base64.getDecoder().decode(current)), Charsets.UTF_8)
            }.getOrNull() ?: return null
            current = decrypted.trim()
        }
        return if (current.startsWith("{")) runCatching { JSONObject(current) }.getOrNull() else null
    }

    fun sha256Hex(value: String): String = digestHex("SHA-256", value.toByteArray(Charsets.UTF_8))

    fun buildRiskFingerprint(deviceCookie: String, userAgent: String, groupId: String = ""): JSONObject {
        val fonts = """["Arial","Helvetica Neue","PingFang SC","Times New Roman"]"""
        val deviceMemory = "16"
        val hardwareConcurrency = "10"
        val timezone = "\"Asia/Shanghai\""
        val cpuClass = "\"not available\""
        val platform = "\"MacIntel\""
        val language = "\"zh-CN\""
        val screenResolution = "[956,1470]"
        val combined = fonts + deviceMemory + hardwareConcurrency + timezone + cpuClass + platform + language + screenResolution
        return JSONObject()
            .put("fonts", sha256Hex(fonts))
            .put("deviceMemory", sha256Hex(deviceMemory))
            .put("hardwareConcurrency", sha256Hex(hardwareConcurrency))
            .put("localgroupId", groupId)
            .put("timezone", timezone)
            .put("cpuClass", sha256Hex(cpuClass))
            .put("platform", platform)
            .put("language", language)
            .put("screenResolution", screenResolution)
            .put("fingerprint", sha256Hex(combined))
            .put("cookieValue", deviceCookie)
            .put("userAgent", userAgent)
            .put("platformAuthenticator", "support")
    }

    private fun digestHex(algorithm: String, bytes: ByteArray): String =
        MessageDigest.getInstance(algorithm).digest(bytes).joinToString("") { "%02x".format(it) }
}
