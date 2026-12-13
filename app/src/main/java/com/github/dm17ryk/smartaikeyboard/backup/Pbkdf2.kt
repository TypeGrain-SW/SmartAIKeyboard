package com.github.dm17ryk.smartaikeyboard.backup

import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * PBKDF2-HMAC-SHA256 (RFC 8018), one 32-byte block: the backup's AES-256 key (#58).
 *
 * Written out over the platform's HmacSHA256 rather than taken from SecretKeyFactory: Android has
 * "PBKDF2WithHmacSHA256" only from API 26 (this app runs from 24), and how a provider turns the
 * password's chars into bytes has differed between Android versions. Here it is always the
 * password's UTF-8 bytes, so a Hebrew or Russian password opens the file on every phone. The tests
 * check it against the JVM's own PBKDF2WithHmacSHA256 and RFC 7914's test vector.
 */
internal object Pbkdf2 {
    const val KEY_BYTES = 32

    fun sha256(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        require(password.isNotEmpty()) { "empty password" }
        require(iterations >= 1) { "iterations" }
        val secret = utf8(password)
        try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret, "HmacSHA256"))
            val u = ByteArray(KEY_BYTES)
            mac.update(salt)
            mac.update(byteArrayOf(0, 0, 0, 1)) // block 1, the only one for a 32-byte key
            mac.doFinal(u, 0)
            val t = u.copyOf()
            for (i in 1 until iterations) {
                mac.update(u)
                mac.doFinal(u, 0)
                for (j in 0 until KEY_BYTES) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            u.fill(0)
            return t
        } finally {
            secret.fill(0)
        }
    }

    private fun utf8(chars: CharArray): ByteArray {
        val encoder = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val buf = encoder.encode(CharBuffer.wrap(chars))
        val out = ByteArray(buf.remaining())
        buf.get(out)
        if (buf.hasArray()) buf.array().fill(0)
        return out
    }
}
