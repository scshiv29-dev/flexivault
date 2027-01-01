package com.shivamchaudhary.flexiauth.vault

import com.shivamchaudhary.flexiauth.crypto.Pbkdf2
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

class DerivedKeys(val encryptionKey: ByteArray, val authHash: String)

/** Byte-compatible with lib/vault/crypto.ts and extension/src/crypto.js. */
object VaultCrypto {
    const val KDF_ITERATIONS = 210_000
    private val AUTH_PERSONALISATION = "flexivault:auth:v1".toByteArray()
    private val random = SecureRandom()

    fun deriveKeys(password: String, kdfSalt: String, iterations: Int = KDF_ITERATIONS): DerivedKeys {
        val salt = decodeBase64(kdfSalt)
        require(salt.size >= 16) { "KDF salt is too short" }
        val bytes = Normalizer.normalize(password, Normalizer.Form.NFKC).toByteArray()
        val material = try { Pbkdf2.derive(bytes, salt, iterations, 64) } finally { bytes.fill(0) }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(material, 32, 32)
            return DerivedKeys(material.copyOfRange(0, 32), encodeBase64(digest.digest(AUTH_PERSONALISATION)))
        } finally {
            material.fill(0)
        }
    }

    fun createKdfSalt(): String = encodeBase64(ByteArray(16).also(random::nextBytes))

    fun keyCheck(key: ByteArray): String =
        encodeBase64(MessageDigest.getInstance("SHA-256").digest(key))

    fun encryptItem(key: ByteArray, item: VaultItem): String = encrypt(key, item.toJson().toString())

    fun decryptItem(key: ByteArray, envelope: String): VaultItem =
        VaultItem.fromJson(JSONObject(decrypt(key, envelope)))

    fun encrypt(key: ByteArray, plaintext: String): String {
        val nonce = ByteArray(12).also(random::nextBytes)
        val sealed = cipher(Cipher.ENCRYPT_MODE, key, nonce).doFinal(plaintext.toByteArray())
        return "v1.${encodeBase64(nonce)}.${encodeBase64(sealed)}"
    }

    fun decrypt(key: ByteArray, envelope: String): String {
        val parts = envelope.split(".")
        require(parts.size == 3 && parts[0] == "v1" && parts[1].isNotEmpty() && parts[2].isNotEmpty()) {
            "Unsupported encrypted payload"
        }
        val opened = cipher(Cipher.DECRYPT_MODE, key, decodeBase64(parts[1])).doFinal(decodeBase64(parts[2]))
        return String(opened, Charsets.UTF_8)
    }

    fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    /** Accepts standard and url-safe alphabets, with or without padding. */
    fun decodeBase64(value: String): ByteArray = Base64.getDecoder().decode(
        value.filterNot(Char::isWhitespace).replace('-', '+').replace('_', '/').trimEnd('='))

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        }
}
