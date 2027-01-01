package com.shivamchaudhary.flexiauth.vault

import java.net.URLDecoder

/** `otpauth://` and Google Authenticator export links; mirrors lib/vault/otpauth.ts. */
object OtpAuth {
    private val URL = Regex("^otpauth://(totp|hotp)/([^?#]*)(?:\\?(.*))?$", RegexOption.IGNORE_CASE)
    private val MIGRATION_DATA = Regex("[?&]data=([^&]+)")

    fun isOtpAuthUrl(value: String) = value.trim().startsWith("otpauth://", ignoreCase = true)
    fun isMigrationUrl(value: String) = value.trim().startsWith("otpauth-migration://", ignoreCase = true)

    fun parse(url: String): TotpConfig {
        val match = requireNotNull(URL.find(url.trim())) { "Not an otpauth URL" }
        require(match.groupValues[1].lowercase() == "totp") {
            "Only time-based (TOTP) authenticators are supported"
        }
        val rawLabel = decode(match.groupValues[2]).replace('+', ' ')
        val params = HashMap<String, String>()
        for (pair in match.groupValues[3].split("&")) {
            if (pair.isEmpty()) continue
            val key = decode(pair.substringBefore("=").replace('+', ' '))
            params[key.lowercase()] = decode(pair.substringAfter("=", "").replace('+', ' '))
        }
        val secret = Otp.normaliseBase32(params["secret"].orEmpty())
        require(secret.isNotEmpty()) { "This QR code does not include a secret" }
        require(Otp.isValidBase32(secret)) { "The secret is not valid base32" }

        val prefixed = ':' in rawLabel
        val paramIssuer = params["issuer"]?.trim().orEmpty()
        val issuer = (if (prefixed) rawLabel.substringBefore(':').trim() else "").ifEmpty { paramIssuer }
        val label = (if (prefixed) rawLabel.substringAfter(':') else rawLabel).trim()
            .ifEmpty { issuer }.ifEmpty { "Authenticator" }
        return TotpConfig(
            secret = secret,
            algorithm = algorithm(params["algorithm"]),
            digits = leadingInt(params["digits"]).takeIf { it in 6..8 } ?: 6,
            period = leadingInt(params["period"]).takeIf { it in 10..300 } ?: 30,
            issuer = issuer,
            label = label,
        )
    }

    fun parseMigration(url: String): List<TotpConfig> {
        val match = requireNotNull(MIGRATION_DATA.find(url)) { "Migration QR code is missing its data payload" }
        val data = try { decode(match.groupValues[1]) } catch (_: IllegalArgumentException) { match.groupValues[1] }
        val root = parseProto(VaultCrypto.decodeBase64(data.replace(' ', '+')))
        return root.filter { it.number == 1 && it.bytes != null }.mapNotNull { entry ->
            val fields = parseProto(entry.bytes!!)
            fun bytes(number: Int) = fields.firstOrNull { it.number == number && it.bytes != null }?.bytes
            fun text(number: Int) = bytes(number)?.toString(Charsets.UTF_8).orEmpty()
            fun number(number: Int) = fields.firstOrNull { it.number == number && it.bytes == null }?.value ?: 0
            val secret = bytes(1)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            if (number(6) == 1L) return@mapNotNull null // HOTP counters cannot be migrated safely.
            val name = text(2)
            val issuer = text(3)
            TotpConfig(
                secret = Otp.encodeBase32(secret),
                algorithm = when (number(4)) { 2L -> "SHA256"; 3L -> "SHA512"; else -> "SHA1" },
                digits = if (number(5) == 2L) 8 else 6,
                period = 30,
                issuer = issuer.ifEmpty { name.substringBefore(':') },
                label = (if (':' in name) name.substringAfter(':') else name).trim()
                    .ifEmpty { issuer }.ifEmpty { "Authenticator" },
            )
        }
    }

    internal fun algorithm(value: String?): String =
        value.orEmpty().trim().uppercase().replaceFirst("-", "").takeIf { it == "SHA256" || it == "SHA512" } ?: "SHA1"

    /** JavaScript parseInt: reads leading digits and ignores the rest. */
    internal fun leadingInt(value: String?): Int =
        Regex("^[+-]?\\d+").find(value.orEmpty().trim())?.value?.toIntOrNull() ?: -1

    // '+' is handled by callers, so protect it from URLDecoder.
    private fun decode(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")

    private class Field(val number: Int, val value: Long, val bytes: ByteArray?)

    private fun parseProto(data: ByteArray): List<Field> {
        val fields = ArrayList<Field>()
        var position = 0
        fun varint(): Long {
            var value = 0L
            var shift = 0
            while (position < data.size) {
                val byte = data[position++].toInt()
                value = value or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return value
                shift += 7
                require(shift <= 49) { "Invalid protobuf varint" }
            }
            throw IllegalArgumentException("Unexpected end of protobuf data")
        }
        while (position < data.size) {
            val key = varint()
            val number = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> fields.add(Field(number, varint(), null))
                2 -> {
                    val length = varint()
                    require(length <= data.size - position) { "Invalid protobuf payload" }
                    fields.add(Field(number, 0, data.copyOfRange(position, position + length.toInt())))
                    position += length.toInt()
                }
                1 -> position += 8
                5 -> position += 4
                else -> throw IllegalArgumentException("Unsupported protobuf wire type")
            }
        }
        return fields
    }
}
