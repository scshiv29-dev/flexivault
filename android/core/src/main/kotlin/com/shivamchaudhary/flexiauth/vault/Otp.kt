package com.shivamchaudhary.flexiauth.vault

import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** RFC 4226 / 6238 codes; mirrors lib/vault/otp.ts. */
object Otp {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val SEPARATORS = Regex("[\\s=-]")
    private val VALID = Regex("^[A-Z2-7]{8,}$")

    fun normaliseBase32(secret: String): String = secret.uppercase().replace(SEPARATORS, "")

    fun isValidBase32(secret: String): Boolean = VALID.matches(normaliseBase32(secret))

    fun encodeBase32(bytes: ByteArray): String = buildString {
        var bits = 0
        var value = 0
        for (byte in bytes) {
            value = ((value and 0xff) shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                append(ALPHABET[(value ushr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) append(ALPHABET[(value shl (5 - bits)) and 31])
    }

    fun decodeBase32(secret: String): ByteArray {
        val clean = normaliseBase32(secret)
        require(clean.isNotEmpty()) { "TOTP secret is empty" }
        val output = ArrayList<Byte>(clean.length * 5 / 8)
        var bits = 0
        var value = 0
        for (char in clean) {
            val index = ALPHABET.indexOf(char)
            require(index >= 0) { "TOTP secret is not valid base32" }
            value = ((value and 0xfff) shl 5) or index
            bits += 5
            if (bits >= 8) {
                output.add((value ushr (bits - 8)).toByte())
                bits -= 8
            }
        }
        return output.toByteArray()
    }

    fun hotp(secret: String, counter: Long, algorithm: String = "SHA1", digits: Int = 6): String {
        val name = if (algorithm == "SHA256" || algorithm == "SHA512") "Hmac$algorithm" else "HmacSHA1"
        val mac = Mac.getInstance(name)
        mac.init(SecretKeySpec(decodeBase32(secret), name))
        val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array())
        val offset = hash.last().toInt() and 0x0f
        val binary = ByteBuffer.wrap(hash, offset, 4).int and 0x7fffffff
        var modulus = 1
        repeat(digits) { modulus *= 10 }
        return (binary % modulus).toString().padStart(digits, '0')
    }

    fun totp(config: TotpConfig, timestamp: Long = System.currentTimeMillis()): String {
        val digits = if (config.digits in 6..8) config.digits else 6
        return hotp(config.secret, timestamp / 1000 / safePeriod(config.period), config.algorithm, digits)
    }

    fun secondsRemaining(period: Int, timestamp: Long = System.currentTimeMillis()): Int =
        safePeriod(period) - ((timestamp / 1000) % safePeriod(period)).toInt()

    fun format(code: String, groupSize: Int = 3): String = code.chunked(groupSize).joinToString(" ")

    private fun safePeriod(period: Int) = if (period > 0) period else 30
}
