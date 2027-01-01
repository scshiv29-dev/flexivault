package com.shivamchaudhary.flexiauth.vault

import org.json.JSONArray
import org.json.JSONObject

data class TotpConfig(
    val secret: String,
    val algorithm: String = "SHA1",
    val digits: Int = 6,
    val period: Int = 30,
    val issuer: String? = null,
    val label: String? = null,
)

data class CardDetails(
    val number: String? = null,
    val holder: String? = null,
    val expiry: String? = null,
    val cvv: String? = null,
    val brand: String? = null,
)

data class IdentityDetails(
    val fullName: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val address: String? = null,
    val company: String? = null,
    val passport: String? = null,
)

/**
 * One decrypted vault record. [extras] holds every top-level field this version
 * does not model (including passkeys, as JSON text), so editing an item never
 * drops data written by the extension or by a newer app.
 */
data class VaultItem(
    val id: String,
    val type: String,
    val name: String,
    val username: String? = null,
    val password: String? = null,
    val urls: List<String> = emptyList(),
    val androidPackages: List<String> = emptyList(),
    val notes: String? = null,
    val totp: TotpConfig? = null,
    val card: CardDetails? = null,
    val identity: IdentityDetails? = null,
    val folder: String? = null,
    val favorite: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val deletedAt: Long? = null,
    val extras: Map<String, String> = emptyMap(),
) {
    /** The stored passkey record, if any. */
    val passkey: JSONObject? by lazy { extras["passkey"]?.takeIf { it.startsWith("{") }?.let(::JSONObject) }

    fun toJson(): JSONObject {
        val json = JSONObject()
        for ((key, text) in extras) json.put(key, JSONArray("[$text]").get(0))
        json.put("id", id).put("type", type).put("name", name)
        json.putOpt("username", username)
        json.putOpt("password", password)
        json.put("urls", JSONArray(urls))
        if (androidPackages.isNotEmpty()) json.put("androidPackages", JSONArray(androidPackages))
        json.putOpt("notes", notes)
        totp?.let {
            json.put("totp", JSONObject()
                .put("secret", it.secret).put("algorithm", it.algorithm)
                .put("digits", it.digits).put("period", it.period)
                .putOpt("issuer", it.issuer).putOpt("label", it.label))
        }
        card?.let {
            json.put("card", JSONObject().putOpt("number", it.number).putOpt("holder", it.holder)
                .putOpt("expiry", it.expiry).putOpt("cvv", it.cvv).putOpt("brand", it.brand))
        }
        identity?.let {
            json.put("identity", JSONObject().putOpt("fullName", it.fullName)
                .putOpt("email", it.email).putOpt("phone", it.phone).putOpt("address", it.address)
                .putOpt("company", it.company).putOpt("passport", it.passport))
        }
        json.putOpt("folder", folder)
        json.put("favorite", favorite).put("createdAt", createdAt).put("updatedAt", updatedAt)
        json.put("deletedAt", deletedAt ?: JSONObject.NULL)
        return json
    }

    companion object {
        private val KNOWN = setOf(
            "id", "type", "name", "username", "password", "urls", "androidPackages", "notes", "totp",
            "card", "identity", "folder", "favorite", "createdAt", "updatedAt", "deletedAt",
        )

        fun fromJson(json: JSONObject): VaultItem {
            val extras = LinkedHashMap<String, String>()
            for (key in json.keys()) {
                if (key !in KNOWN) extras[key] = JSONArray().put(json.get(key)).toString().drop(1).dropLast(1)
            }
            return VaultItem(
                id = json.getString("id"),
                type = json.text("type") ?: "login",
                name = json.text("name") ?: "",
                username = json.text("username"),
                password = json.text("password"),
                urls = json.strings("urls"),
                androidPackages = json.strings("androidPackages"),
                notes = json.text("notes"),
                totp = json.optJSONObject("totp")?.let {
                    TotpConfig(
                        secret = it.text("secret") ?: "",
                        algorithm = it.text("algorithm") ?: "SHA1",
                        digits = it.optInt("digits", 6),
                        period = it.optInt("period", 30),
                        issuer = it.text("issuer"),
                        label = it.text("label"),
                    )
                },
                card = json.optJSONObject("card")?.let {
                    CardDetails(it.text("number"), it.text("holder"), it.text("expiry"), it.text("cvv"), it.text("brand"))
                },
                identity = json.optJSONObject("identity")?.let {
                    IdentityDetails(it.text("fullName"), it.text("email"), it.text("phone"),
                        it.text("address"), it.text("company"), it.text("passport"))
                },
                folder = json.text("folder"),
                favorite = json.optBoolean("favorite", false),
                createdAt = json.optLong("createdAt", 0),
                updatedAt = json.optLong("updatedAt", 0),
                deletedAt = json.optLong("deletedAt", 0).takeIf { it > 0 },
                extras = extras,
            )
        }
    }
}

/** Null for both a missing key and JSON null; Android's optString returns "null" for the latter. */
internal fun JSONObject.text(key: String): String? =
    if (!has(key) || isNull(key)) null else get(key).toString()

internal fun JSONObject.strings(key: String): List<String> {
    val array = optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).filter { !array.isNull(it) }.map { array.get(it).toString() }
}
