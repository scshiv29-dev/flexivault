package com.shivamchaudhary.flexiauth

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.shivamchaudhary.flexiauth.data.KeystoreSecrets
import com.shivamchaudhary.flexiauth.data.QrCodes
import com.shivamchaudhary.flexiauth.data.SqliteVaultStore
import com.shivamchaudhary.flexiauth.vault.ConnectLink
import com.shivamchaudhary.flexiauth.vault.SecretStore
import com.shivamchaudhary.flexiauth.vault.StoredItem
import java.io.File
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DataTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val folder = File(context.filesDir, "SQLite")

    private fun reactNative(name: String, vararg sql: String) {
        folder.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(File(folder, name), null).use { old -> sql.forEach(old::execSQL) }
    }

    @Test fun readsADatabaseMadeByTheReactNativeApp() {
        reactNative("flexivault.db",
            "CREATE TABLE vault_meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)",
            "CREATE TABLE vault_items (id TEXT PRIMARY KEY NOT NULL, data TEXT NOT NULL, updated_at INTEGER NOT NULL)",
            "INSERT INTO vault_meta VALUES ('vault.kdfSalt', 'salt')",
            "INSERT INTO vault_items VALUES ('a', 'v1.x.y', 1700000000123), ('b', 'v1.p.q', 1700000000456)")
        val store = SqliteVaultStore(context)
        assertEquals(mapOf("vault.kdfSalt" to "salt"), store.meta())
        assertEquals(listOf("b" to 1700000000456, "a" to 1700000000123), store.items().map { it.id to it.updatedAt })

        store.save(listOf(StoredItem("a", "v1.new.z", 1700000000999)), mapOf("vault.dirty" to "1"))
        val reopened = SqliteVaultStore(context)
        assertEquals("v1.new.z", reopened.items().first().data)
        assertEquals("1", reopened.meta()["vault.dirty"])
    }

    /** Without this list, passkeys in Chrome and Edge are refused. */
    @Test fun shipsTheTrustedBrowserList() {
        val list = context.assets.open("passkey_privileged_apps.json").bufferedReader().readText()
        assertTrue(JSONObject(list).getJSONArray("apps").length() > 0)
        assertTrue("com.android.chrome" in list && "com.microsoft.emmx" in list)
    }

    @Test fun readsItemsLargerThanOneCursorWindow() {
        val large = buildString { while (length < 5_000_000) append(length).append('/') }
        SqliteVaultStore(context).save(listOf(StoredItem("big", large, 2), StoredItem("small", "x", 1)), emptyMap())
        val items = SqliteVaultStore(context).items()
        assertEquals(listOf("big", "small"), items.map { it.id })
        assertTrue(items[0].data == large)
    }

    @Test fun aFailedWriteChangesNothing() {
        val store = SqliteVaultStore(context)
        store.save(listOf(StoredItem("a", "old", 1)), mapOf("k" to "1"))
        SQLiteDatabase.openDatabase(File(folder, "flexivault.db").path, null, 0).use {
            it.execSQL("CREATE TRIGGER no BEFORE INSERT ON vault_items WHEN NEW.id = 'bad' BEGIN SELECT RAISE(ABORT, 'no'); END")
        }
        try {
            store.replaceAll(listOf(StoredItem("b", "new", 2), StoredItem("bad", "new", 3)), mapOf("k" to "2"))
            fail("the write should fail")
        } catch (_: Exception) { }
        assertEquals(listOf(StoredItem("a", "old", 1)), store.items())
        assertEquals("1", store.meta()["k"])
    }

    @Test fun keepsADamagedDatabaseFile() {
        folder.mkdirs()
        val file = File(folder, "flexivault.db").apply { writeBytes(ByteArray(8192) { 7 }) }
        try { SqliteVaultStore(context).meta(); fail("a damaged file should not open") } catch (_: Exception) { }
        assertEquals(8192L, file.length())
    }

    @Test fun findsCodesOfThePreviousApp() {
        assertTrue(SqliteVaultStore(context).legacyEntries().isEmpty())
        reactNative("flexiauth", "CREATE TABLE verifydb (id INTEGER PRIMARY KEY, digits INT, issuer TEXT, label TEXT, period INT, secret TEXT)",
            "INSERT INTO verifydb (digits, issuer, label, period, secret) VALUES (6, 'GitHub', 'me', 30, 'JBSWY3DPEHPK3PXP')")
        val entry = SqliteVaultStore(context).legacyEntries().single()
        assertEquals(listOf("JBSWY3DPEHPK3PXP", "GitHub", "me", 6, 30), listOf(entry.secret, entry.issuer, entry.label, entry.digits, entry.period))
    }

    private val key: SecretKey = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val preferences = context.getSharedPreferences("SecureStore", Context.MODE_PRIVATE)
    private fun expo(value: String, suffix: Boolean): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        return JSONObject().put("ct", Base64.encodeToString(cipher.doFinal(value.toByteArray()), Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)).put("tlen", 128).put("scheme", "aes")
            .put("usesKeystoreSuffix", suffix).put("keystoreAlias", "key_v1").put("requireAuthentication", false).toString()
    }

    @Test fun readsSecretsSavedByExpo() {
        val aliases = ArrayList<String>()
        val secrets = KeystoreSecrets(context) { alias, _ -> aliases += alias; key }
        preferences.edit().putString("key_v1-${SecretStore.TOKEN}", expo("token-é", true)).putString("old", expo("older", false)).commit()
        assertEquals("token-é", secrets.get(SecretStore.TOKEN))
        assertEquals("older", secrets.get("old"))
        assertEquals(listOf("AES/GCM/NoPadding:key_v1:keystoreUnauthenticated", "AES/GCM/NoPadding:key_v1"), aliases)
    }

    @Test fun savesSecretsInTheExpoFormat() {
        val secrets = KeystoreSecrets(context) { _, _ -> key }
        secrets.set(SecretStore.TOKEN, "abc")
        val json = JSONObject(preferences.getString("key_v1-${SecretStore.TOKEN}", null)!!)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(json.getInt("tlen"), Base64.decode(json.getString("iv"), 0)))
        }
        assertEquals("abc", String(cipher.doFinal(Base64.decode(json.getString("ct"), 0))))
        assertEquals("abc", secrets.get(SecretStore.TOKEN))
        secrets.set(SecretStore.TOKEN, null)
        assertNull(secrets.get(SecretStore.TOKEN))
        assertTrue(preferences.all.isEmpty())
    }

    @Test fun anUnreadableSecretCountsAsMissing() {
        preferences.edit().putString("key_v1-a", expo("x", true)).putString("key_v1-b", "not json").commit()
        assertNull(KeystoreSecrets(context) { _, _ -> null }.get("a"))
        assertNull(KeystoreSecrets(context) { _, _ -> SecretKeySpec(ByteArray(32), "AES") }.get("a"))
        assertNull(KeystoreSecrets(context) { _, _ -> key }.get("b"))
    }

    @Test fun readsTheQrCodesItDraws() {
        val text = ConnectLink("https://vault.example.com", "me@example.com").build()
        val matrix = QrCodes.encode(text)
        val cell = 6
        val image = Bitmap.createBitmap(matrix.width * cell, matrix.height * cell, Bitmap.Config.ARGB_8888)
        for (y in 0 until image.height) for (x in 0 until image.width) image.setPixel(x, y, if (matrix[x / cell, y / cell]) Color.BLACK else Color.WHITE)
        assertEquals(ConnectLink.parse(text), ConnectLink.parse(QrCodes.decode(image)!!))
        image.eraseColor(Color.WHITE)
        assertNull(QrCodes.decode(image))
    }
}
