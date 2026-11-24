package com.lzx21.schedule.tju

import java.net.URI
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** Implements the school's form encoding over HTTPS. */
internal object TjuCas {
    private val formTag = Regex("""<form\b([^>]*)>([\s\S]*?)</form\s*>""", RegexOption.IGNORE_CASE)
    private val inputTag = Regex("""<input\b([^>]*)>""", RegexOption.IGNORE_CASE)
    private val imageTag = Regex("""<img\b([^>]*)>""", RegexOption.IGNORE_CASE)
    private val attribute = Regex("""([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")

    fun challenge(html: String, page: URI): TjuForm {
        val form = formTag.findAll(html).singleOrNull { attributes(it.groupValues[1])["id"] == "loginForm" }
            ?: throw TjuFailure(TjuProblem.LOGIN_PAGE)
        val info = attributes(form.groupValues[1])
        val action = page.resolve(info["action"] ?: throw TjuFailure(TjuProblem.LOGIN_PAGE))
        if (!TjuEndpoints.login(action) || !info["method"].equals("post", ignoreCase = true)) {
            throw TjuFailure(TjuProblem.LOGIN_PAGE)
        }
        val content = form.groupValues[2]
        val inputs = inputTag.findAll(content).map { attributes(it.groupValues[1]) }.toList()
        fun hidden(name: String) = inputs.singleOrNull { it["name"] == name && it["type"] == "hidden" }?.get("value")
            ?.takeIf { it.isNotBlank() && it.length <= 256 } ?: throw TjuFailure(TjuProblem.LOGIN_PAGE)
        if (hidden("_eventId") != "submit" || inputs.none { it["name"] == "code" }) throw TjuFailure(TjuProblem.LOGIN_PAGE)
        val image = imageTag.findAll(content).map { attributes(it.groupValues[1]) }
            .singleOrNull { it["id"] == "codeImage" }?.get("src")?.let(page::resolve)
            ?.takeIf(TjuEndpoints::captcha) ?: throw TjuFailure(TjuProblem.LOGIN_PAGE)
        return TjuForm(action, image, hidden("lt"), hidden("execution"))
    }

    private fun attributes(text: String) = attribute.findAll(text).associate { match ->
        match.groupValues[1].lowercase() to (match.groups[2] ?: match.groups[3] ?: match.groups[4])!!.value.replace("&amp;", "&")
    }

    fun encode(value: String): String {
        // CAS passes zero-padded groups of four UTF-16 code units through three DES encryptions.
        val ciphers = "123".map { digit ->
            Cipher.getInstance("DES/ECB/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(schoolKey(digit), "DES"))
            }
        }
        val hex = "0123456789ABCDEF"
        return buildString {
            value.chunked(4).forEach { group ->
                ciphers.fold(block(group)) { bytes, cipher -> cipher.doFinal(bytes) }.forEach { byte ->
                    val number = byte.toInt() and 255
                    append(hex[number ushr 4])
                    append(hex[number and 15])
                }
            }
        }
    }

    // Translate the school's legacy PC-1 ordering into the input order expected by standard DES.
    private fun schoolKey(digit: Char): ByteArray {
        val standardPc1 = intArrayOf(
            57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26, 18, 10, 2,
            59, 51, 43, 35, 27, 19, 11, 3, 60, 52, 44, 36,
            63, 55, 47, 39, 31, 23, 15, 7, 62, 54, 46, 38, 30, 22, 14, 6,
            61, 53, 45, 37, 29, 21, 13, 5, 28, 20, 12, 4,
        )
        val original = block(digit.toString())
        return ByteArray(8).apply {
            standardPc1.forEachIndexed { index, position ->
                val inputByte = 7 - index % 8
                val bit = (original[inputByte].toInt() ushr (7 - index / 8)) and 1
                val outputBit = position - 1
                val outputByte = outputBit / 8
                this[outputByte] = (this[outputByte].toInt() or (bit shl (7 - outputBit % 8))).toByte()
            }
        }
    }

    private fun block(text: String) = ByteArray(8).apply {
        text.forEachIndexed { index, character ->
            this[index * 2] = (character.code ushr 8).toByte()
            this[index * 2 + 1] = character.code.toByte()
        }
    }
}

internal class TjuForm(val action: URI, val imageUrl: URI, private val ticket: String, private val execution: String) {
    fun fields(account: String, password: String, captcha: String) = mapOf(
        "code" to captcha, "ul" to account.length.toString(), "pl" to password.length.toString(),
        "lt" to ticket, "rsa" to TjuCas.encode(account + password + ticket),
        "execution" to execution, "_eventId" to "submit",
    )
}
