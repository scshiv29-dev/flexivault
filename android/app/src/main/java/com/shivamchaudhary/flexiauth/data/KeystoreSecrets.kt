package com.shivamchaudhary.flexiauth.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.shivamchaudhary.flexiauth.vault.SecretStore
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * Reads and writes the format of expo-secure-store, so a sign-in or biometric
 * key saved by version 1 (React Native) keeps working, and a rollback can read
 * values saved here. A value that cannot be read counts as missing: the user
 * signs in again or turns biometrics back on, and the vault is untouched.
 */
class KeystoreSecrets(
    context: Context,
    private val findKey: (alias: String, create: Boolean) -> SecretKey? = ::keystoreKey,
) : SecretStore {
    private val preferences = context.getSharedPreferences("SecureStore", Context.MODE_PRIVATE)

    override fun get(name: String): String? = try {
        // Early versions stored values without the service prefix.
        (preferences.getString(SERVICE + "-" + name, null) ?: preferences.getString(name, null))?.let(::open)
    } catch (_: Exception) {
        null
    }

    private fun open(stored: String): String? {
        val json = JSONObject(stored)
        if (json.optString("scheme") != "aes" || json.optBoolean("requireAuthentication")) return null
        val key = findKey(if (json.optBoolean("usesKeystoreSuffix")) ALIAS else OLD_ALIAS, false) ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key,
            GCMParameterSpec(json.getInt("tlen"), Base64.decode(json.getString("iv"), Base64.DEFAULT)))
        return cipher.doFinal(Base64.decode(json.getString("ct"), Base64.DEFAULT)).toString(Charsets.UTF_8)
    }

    override fun set(name: String, value: String?) {
        val editor = preferences.edit().remove(name)
        if (value == null) {
            editor.remove("$SERVICE-$name")
        } else {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, checkNotNull(findKey(ALIAS, true)))
            val sealed = cipher.doFinal(value.toByteArray())
            editor.putString("$SERVICE-$name", JSONObject()
                .put("ct", Base64.encodeToString(sealed, Base64.NO_WRAP))
                .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .put("tlen", 128)
                .put("scheme", "aes")
                .put("usesKeystoreSuffix", true)
                .put("keystoreAlias", SERVICE)
                .put("requireAuthentication", false).toString())
        }
        check(editor.commit()) { "This device could not save to secure storage." }
    }

    private companion object {
        const val SERVICE = "key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val OLD_ALIAS = "$TRANSFORMATION:$SERVICE"
        const val ALIAS = "$OLD_ALIAS:keystoreUnauthenticated"

        fun keystoreKey(alias: String, create: Boolean): SecretKey? {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(alias, null) as? SecretKey)?.let { return it }
            if (!create) return null
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        }
    }
}
