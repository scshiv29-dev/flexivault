package com.shivamchaudhary.flexiauth.vault

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Output of version 1's TypeScript code, which these formats must keep matching.
 * Do not regenerate the file: existing vaults depend on it.
 */
class VectorsTest {
    private val vectors = JSONObject(javaClass.getResource("/vectors.json")!!.readText())
    private val key = VaultCrypto.decodeBase64(vectors.getString("key"))

    private fun each(name: String) = vectors.getJSONArray(name).let { array ->
        (0 until array.length()).map { array.getJSONObject(it) }.also { assertTrue(it.isNotEmpty()) }
    }

    /** JS omits undefined fields and may leave empty optional ones; compare meaning, not spelling. */
    private fun clean(value: Any?): Any? = when (value) {
        is JSONObject -> value.keySet().associateWith { clean(value.get(it)) }
            .filterValues { it != null && it != "" && it != false && it != emptyList<Any>() }.toSortedMap()
        is JSONArray -> value.map(::clean)
        JSONObject.NULL -> null
        is Number -> value.toLong()
        else -> value
    }

    private fun draftJson(item: VaultItem) = item.toJson().apply {
        listOf("id", "createdAt", "updatedAt", "deletedAt").forEach(::remove)
    }

    @Test fun keysMatch() = each("kdf").forEach {
        val keys = VaultCrypto.deriveKeys(it.getString("password"), it.getString("salt"), it.getInt("iterations"))
        assertEquals(it.getString("encryptionKey"), VaultCrypto.encodeBase64(keys.encryptionKey))
        assertEquals(it.getString("authHash"), keys.authHash)
        assertEquals(it.getString("keyCheck"), VaultCrypto.keyCheck(keys.encryptionKey))
    }

    @Test fun envelopesDecryptAndKeepEveryField() {
        val output = JSONArray()
        each("envelopes").forEach {
            val item = VaultCrypto.decryptItem(key, it.getString("envelope"))
            assertEquals(clean(it.getJSONObject("item")), clean(item.toJson()))
            val sealed = VaultCrypto.encryptItem(key, item)
            assertEquals(item, VaultCrypto.decryptItem(key, sealed))
            output.put(JSONObject().put("item", it.getJSONObject("item")).put("envelope", sealed))
        }
        // Read back by scripts/check-native-envelopes.mjs with the extension's crypto.
        File("build/kotlin-envelopes.json").apply { parentFile.mkdirs() }
            .writeText(JSONObject().put("key", vectors.getString("key")).put("envelopes", output).toString())
    }

    @Test fun tamperedOrForeignEnvelopesFail() {
        val envelope = each("envelopes")[0].getString("envelope")
        assertThrows(Exception::class.java) { VaultCrypto.decryptItem(ByteArray(32), envelope) }
        for (bad in listOf("", "v2.a.b", "v1.a", "$envelope.x")) {
            assertThrows(IllegalArgumentException::class.java) { VaultCrypto.decrypt(key, bad) }
        }
    }

    @Test fun codesMatch() = each("totp").forEach {
        val config = TotpConfig(it.getString("secret"), it.getString("algorithm"), it.getInt("digits"), it.getInt("period"))
        assertEquals(it.toString(), it.getString("code"), Otp.totp(config, it.getLong("timestamp")))
    }

    private fun json(config: TotpConfig) =
        VaultItem(id = "x", type = "totp", name = "x", totp = config).toJson().getJSONObject("totp")

    /** RFC 4226 appendix D and RFC 6238 appendix B. */
    @Test fun codesMatchTheStandards() {
        val secret = Otp.encodeBase32("12345678901234567890".toByteArray())
        listOf("755224", "287082", "359152", "969429", "338314", "254676", "287922", "162583", "399871", "520489")
            .forEachIndexed { counter, code -> assertEquals(code, Otp.hotp(secret, counter.toLong())) }
        mapOf(
            59L to "94287082", 1111111109L to "07081804", 1111111111L to "14050471",
            1234567890L to "89005924", 2000000000L to "69279037", 20000000000L to "65353130",
        ).forEach { (second, code) -> assertEquals(code, Otp.hotp(secret, second / 30, digits = 8)) }
    }

    @Test fun otpauthMatches() {
        each("otpauth").forEach {
            val url = it.getString("url")
            if (it.has("error")) {
                val error = assertThrows(url, IllegalArgumentException::class.java) { OtpAuth.parse(url) }
                assertEquals(it.getString("error"), error.message)
            } else {
                assertEquals(url, clean(it.getJSONObject("value")), clean(json(OtpAuth.parse(url))))
            }
        }
        val migration = vectors.getJSONObject("migration")
        assertEquals(clean(migration.getJSONArray("value")),
            OtpAuth.parseMigration(migration.getString("url")).map { clean(json(it)) })
    }

    @Test fun importsMatch() = each("imports").forEach {
        val name = it.getString("filename")
        if (it.has("error")) {
            val error = assertThrows(name, IllegalArgumentException::class.java) { Importer.import(name, it.getString("text")) }
            assertEquals(it.getString("error"), error.message)
            return@forEach
        }
        val expected = it.getJSONObject("value")
        val actual = Importer.import(name, it.getString("text"))
        assertEquals(name, expected.getString("format"), actual.format)
        assertEquals(name, expected.getInt("skipped"), actual.skipped)
        assertEquals(name, expected.getInt("totalRows"), actual.totalRows)
        assertEquals(name, expected.getJSONArray("warnings").toList(), actual.warnings)
        assertEquals(name, clean(expected.getJSONArray("drafts")), actual.drafts.map { draft -> clean(draftJson(draft)) })
    }

    private fun ids(items: List<VaultItem>) = items.map { it.id }

    @Test fun presentationMatches() {
        val items = each("views").map {
            val item = VaultItem.fromJson(it.getJSONObject("item"))
            assertEquals(item.id, it.getString("label"), Presentation.typeLabel(item))
            assertEquals(item.id, it.getString("subtitle"), Presentation.subtitle(item))
            item
        }
        assertEquals(vectors.getJSONArray("icons").toList(), items.map(Presentation::icon))
        assertEquals(each("alphabetical").map { it.getString("letter") to it.getJSONArray("ids").toList() },
            Presentation.alphabetical(items).map { (letter, group) -> letter.toString() to ids(group) })
        each("filters").forEach {
            assertEquals(it.toString(), it.getJSONArray("ids").toList(),
                ids(Presentation.filter(items, it.getString("category"), it.getString("query"))))
        }
        assertEquals(each("groups").map { it.getString("name") to it.getInt("count") },
            Presentation.groups(items).map { it.name to it.items.size })

        val expected = vectors.getJSONObject("security")
        val report = SecurityReport.analyse(items)
        assertEquals(expected.getInt("score"), report.score)
        assertEquals(expected.getString("label"), report.label)
        assertEquals(expected.getJSONArray("suggestions").toList(), report.suggestions)
        assertEquals(expected.getJSONArray("weak").toList(), ids(report.weak))
        assertEquals(expected.getJSONArray("reused").toList(), report.reused.map(::ids))
        assertEquals(expected.getJSONArray("missing2fa").toList(), ids(report.missing2fa))
        assertEquals(expected.getJSONArray("stale").toList(), ids(report.stale))
    }

    @Test fun strengthLinksAndWordsMatch() {
        each("strength").forEach {
            val strength = Passwords.strength(it.getString("password"))
            assertEquals(it.getInt("score"), strength.score)
            assertEquals(it.getString("label"), strength.label)
            assertEquals(it.getInt("percent"), Math.round(strength.fraction * 100))
        }
        each("links").forEach {
            val link = ConnectLink.parse(it.getString("link"))
            val value = it.optJSONObject("value")
            assertEquals(it.getString("link"),
                value?.let { json -> ConnectLink(json.getString("server"), json.text("email"), json.text("invite")) }, link)
        }
        assertEquals(vectors.getString("builtLink"), ConnectLink("https://v.example/", " A+b@Example.com ", "fv_1").build())
        val words = vectors.getJSONObject("words")
        assertEquals(words.getInt("count"), Passwords.words.size)
        assertEquals(words.getString("first"), Passwords.words.first())
        assertEquals(words.getString("last"), Passwords.words.last())
    }

    @Test fun deviceQueuesMatch() {
        val expected = vectors.getJSONObject("queues")
        val now = expected.getLong("now")
        val existing = VaultItem.fromJson(expected.getJSONObject("existing"))
        fun find(id: String) = existing.takeIf { it.id == id }
        expected.getJSONArray("hosts").forEach {
            it as JSONObject
            assertEquals(it.getString("url"), it.text("host"), Autofill.host(it.getString("url")))
        }
        val views = each("views").map { VaultItem.fromJson(it.getJSONObject("item")) }
        assertEquals(clean(expected.getJSONObject("autofill")),
            clean(JSONObject(Autofill.payload(views + existing + existing.copy(deletedAt = null)))))
        assertEquals(clean(expected.getJSONArray("mergedSaves")), PendingSave.parse(expected.getString("saves"), now)
            .map { clean(it.mergeInto(find(it.itemId), now).toJson()) })
        val merged = Passkeys.parsePending(expected.getString("passkeys"), now).map { it.mergeInto(find(it.itemId), now) }
        assertEquals(clean(expected.getJSONArray("mergedPasskeys")), merged.map { clean(it.toJson()) })
        assertEquals(clean(expected.getJSONObject("passkeySync")),
            clean(JSONObject(Passkeys.syncPayload(merged + merged[1].copy(id = "deleted-01", deletedAt = 9), now))))
        for (corrupt in listOf("", "[]", "{}", "{\"version\":2,\"saves\":[]}")) {
            assertTrue(PendingSave.parse(corrupt).isEmpty() && Passkeys.parsePending(corrupt).isEmpty())
        }
    }

    @Test fun generatorHonoursOptions() = repeat(200) {
        val digits = Passwords.generate(PasswordOptions(12, lowercase = false, uppercase = false, symbols = false))
        assertTrue(digits, Regex("[2-9]{12}").matches(digits))
        val full = Passwords.generate(PasswordOptions())
        assertTrue(full.length == 20 && full.any(Char::isDigit) && full.any(Char::isUpperCase) && full.none { it in "O0oIl1|" })
    }
}
