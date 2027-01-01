package com.shivamchaudhary.flexiauth.vault

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private val ITEM_ID = Regex("^[A-Za-z0-9_-]{8,64}$")

private fun JSONObject.trimmed(key: String, max: Int): String = (opt(key) as? String)?.trim()?.take(max).orEmpty()
private fun JSONObject.positive(key: String): Long? = (opt(key) as? Number)?.toLong()?.takeIf { it > 0 }

/** Rows of a native queue, or nothing if the queue is corrupt. */
private fun queue(json: String, name: String, max: Int): List<JSONObject> {
    val root = try { JSONObject(json) } catch (_: JSONException) { return emptyList() }
    if (root.opt("version") != 1) return emptyList()
    val array = root.optJSONArray(name) ?: return emptyList()
    return (0 until minOf(array.length(), max)).mapNotNull(array::optJSONObject)
}

/** The login-only cache read by the autofill service; mirrors lib/vault/autofill.ts. */
object Autofill {
    const val MAX_PACKAGES = 20
    private const val MAX_HOSTS = 20
    private const val MAX_LOGINS = 5000
    private val PACKAGE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_]+)+$")
    private val SCHEME = Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)
    private val SEPARATOR = Regex("[\\s,;]+")
    private val SPACE = Regex("\\s")

    fun isPackageName(value: String): Boolean = PACKAGE.matches(value.trim())

    fun splitPackages(value: String): List<String> = value.split(SEPARATOR).filter(String::isNotEmpty).distinct()

    fun host(url: String): String? {
        val authority = url.trim().replace(SCHEME, "").split('/', '?', '#').first()
        val host = if (authority.startsWith("[")) {
            authority.substringBefore(']', "").drop(1)
        } else {
            authority.substringAfterLast('@').substringBefore(':')
        }
        return host.lowercase().removeSuffix(".").removePrefix("www.")
            .takeIf { it.isNotEmpty() && !SPACE.containsMatchIn(it) }
    }

    internal fun siteHosts(urls: List<String>): List<String> =
        urls.mapNotNull(::host).filter { it == "localhost" || '.' in it }.distinct()

    fun payload(items: List<VaultItem>): String {
        val logins = items.asSequence()
            .filter { it.deletedAt == null && it.type == "login" && !it.password.isNullOrEmpty() && it.name.isNotBlank() }
            .distinctBy { it.id }.take(MAX_LOGINS)
            .map {
                JSONObject().put("id", it.id).put("name", it.name)
                    .putOpt("username", it.username?.trim()?.ifEmpty { null })
                    .put("password", it.password)
                    .put("hosts", JSONArray(siteHosts(it.urls).take(MAX_HOSTS)))
                    .put("packages", JSONArray(it.androidPackages.filter(PACKAGE::matches).distinct().take(MAX_PACKAGES)))
            }
        return JSONObject().put("version", 1).put("logins", JSONArray(logins.toList())).toString()
    }
}

/** A login confirmed in the autofill save overlay, waiting for the vault to unlock; mirrors autofill-save.ts. */
data class PendingSave(
    val itemId: String, val name: String, val username: String?, val password: String,
    val hosts: List<String>, val packages: List<String>, val createdAt: Long,
) {
    /** An existing item keeps its notes, folder and codes; only the credential fields change. */
    fun mergeInto(existing: VaultItem?, now: Long): VaultItem {
        val urls = hosts.map(::siteUrl)
        if (existing == null) {
            return VaultItem(id = itemId, type = "login", name = name, username = username, password = password,
                urls = urls, androidPackages = packages, createdAt = createdAt, updatedAt = now)
        }
        return existing.copy(type = "login", name = name, username = username ?: existing.username, password = password,
            urls = (existing.urls + urls).distinct(), androidPackages = (existing.androidPackages + packages).distinct(),
            deletedAt = null, updatedAt = now)
    }

    companion object {
        fun parse(json: String, now: Long = System.currentTimeMillis()): List<PendingSave> {
            val byId = LinkedHashMap<String, PendingSave>()
            for (row in queue(json, "saves", 100)) {
                val id = row.trimmed("itemId", 64)
                val name = row.trimmed("name", 200)
                val password = (row.opt("password") as? String)?.take(4096).orEmpty()
                if (!ITEM_ID.matches(id) || name.isEmpty() || password.isEmpty()) continue
                fun list(key: String, maxLength: Int) = row.strings(key).map(String::trim)
                    .filter { it.length in 1..maxLength }.take(20)
                val save = PendingSave(id, name, row.trimmed("username", 500).ifEmpty { null }, password,
                    Autofill.siteHosts(list("hosts", 255)),
                    list("packages", 200).filter(Autofill::isPackageName).distinct(),
                    row.positive("createdAt") ?: now)
                val previous = byId[id]
                if (previous == null || save.createdAt >= previous.createdAt) byId[id] = save
            }
            return byId.values.toList()
        }
    }
}

/** Passkeys exchanged with the Android credential provider; mirrors lib/vault/passkeys.ts. */
object Passkeys {
    private const val MAX_BINARY = 1368
    private val BASE64URL = Regex("^[A-Za-z0-9_-]+$")
    private val RP_ID = Regex("^[a-z0-9.-]+$")

    class Pending(val itemId: String, val record: JSONObject) {
        val credentialId: String = record.getString("credentialId")

        fun mergeInto(existing: VaultItem?, now: Long): VaultItem {
            val url = siteUrl(record.getString("rpId"))
            val userName = record.getString("userName")
            val displayName = record.getString("displayName")
            val passkey = "passkey" to record.toString()
            if (existing == null) {
                return VaultItem(id = itemId, type = "login", name = displayName, username = userName, urls = listOf(url),
                    createdAt = record.getLong("createdAt"), updatedAt = now, extras = mapOf(passkey))
            }
            return existing.copy(type = "login", name = existing.name.ifEmpty { displayName },
                username = existing.username.orEmpty().ifEmpty { userName }, urls = (existing.urls + url).distinct(),
                deletedAt = null, updatedAt = now, extras = existing.extras + passkey)
        }
    }

    /** Corrupt or incomplete passkeys are skipped rather than imported with an unusable key. */
    fun parsePending(json: String, now: Long = System.currentTimeMillis()): List<Pending> {
        val byCredential = LinkedHashMap<String, Pending>()
        for (row in queue(json, "credentials", 500)) {
            val itemId = row.trimmed("vaultItemId", 64)
            if (!ITEM_ID.matches(itemId)) continue
            val record = record(row, row.trimmed("userName", 500), row.trimmed("displayName", 500), now) ?: continue
            Pending(itemId, record).let { byCredential[it.credentialId] = it }
        }
        return byCredential.values.toList()
    }

    /** [items] must include tombstones, so a passkey deleted elsewhere leaves this device too. */
    fun syncPayload(items: List<VaultItem>, now: Long = System.currentTimeMillis()): String {
        val credentials = LinkedHashMap<String, JSONObject>()
        val deleted = LinkedHashSet<String>()
        for (item in items) {
            val passkey = item.passkey ?: continue
            if (!ITEM_ID.matches(item.id)) continue
            if (item.deletedAt != null) { deleted.add(item.id); continue }
            val record = record(passkey, item.username.orEmpty().trim().take(500).ifEmpty { passkey.trimmed("userName", 500) },
                item.name.trim().take(500).ifEmpty { passkey.trimmed("displayName", 500) }, now) ?: continue
            credentials[record.getString("credentialId")] = record.put("vaultItemId", item.id).put("pending", false)
        }
        return JSONObject().put("version", 1).put("credentials", JSONArray(credentials.values))
            .put("deletedVaultItemIds", JSONArray(deleted)).toString()
    }

    private fun record(source: JSONObject, userName: String, displayName: String, now: Long): JSONObject? {
        fun binary(key: String, max: Int) =
            source.trimmed(key, max).trimEnd('=').takeIf(BASE64URL::matches)
        fun p256(key: String) = binary(key, 64)?.takeIf { it.length == 43 }
        val rpId = source.trimmed("rpId", 253).lowercase().takeIf(::isRpId) ?: return null
        val user = userName.ifEmpty { rpId }
        return JSONObject()
            .put("credentialId", binary("credentialId", MAX_BINARY) ?: return null)
            .put("rpId", rpId)
            .put("userHandle", binary("userHandle", MAX_BINARY) ?: return null)
            .put("userName", user)
            .put("displayName", displayName.ifEmpty { user })
            .put("privateKey", p256("privateKey") ?: return null)
            .put("publicKeyX", p256("publicKeyX") ?: return null)
            .put("publicKeyY", p256("publicKeyY") ?: return null)
            .put("createdAt", source.positive("createdAt") ?: now)
            .putOpt("lastUsedAt", source.positive("lastUsedAt"))
            .put("signCount", source.positive("signCount") ?: 0L)
    }

    private fun isRpId(value: String): Boolean = value == "localhost" ||
        (RP_ID.matches(value) && '.' in value && !value.startsWith('.') && !value.endsWith('.') && ".." !in value)
}

private fun siteUrl(host: String) = if (host == "localhost") "http://localhost" else "https://$host"
