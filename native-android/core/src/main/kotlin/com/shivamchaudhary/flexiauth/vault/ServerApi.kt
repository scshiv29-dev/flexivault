package com.shivamchaudhary.flexiauth.vault

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class ApiException(message: String, val status: Int, val code: String, val data: JSONObject = JSONObject()) :
    Exception(message)

data class ServerInfo(val name: String, val version: String?, val registrationOpen: Boolean, val inviteRequired: Boolean)
data class Prelogin(val email: String, val kdfSalt: String, val kdfIterations: Int, val totpEnabled: Boolean)
data class Account(
    val token: String, val email: String, val kdfSalt: String, val kdfIterations: Int,
    val totpEnabled: Boolean, val revision: Long, val createdAt: Long,
)

/** Blocking client for the sync server; call it from an IO dispatcher. Mirrors lib/vault/api.ts. */
class ServerApi(baseUrl: String) {
    val baseUrl: String = normaliseUrl(baseUrl)

    fun serverInfo(): ServerInfo = request("/api/server-info").let {
        ServerInfo(it.text("name") ?: "FlexiVault", it.text("version"), it.optBoolean("registrationOpen"), it.optBoolean("inviteRequired"))
    }

    fun prelogin(email: String): Prelogin =
        request("/api/accounts/prelogin", "POST", JSONObject().put("email", email)).let {
            Prelogin(it.getString("email"), it.getString("kdfSalt"), it.getInt("kdfIterations"), it.optBoolean("totpEnabled"))
        }

    fun register(email: String, authHash: String, kdfSalt: String, kdfIterations: Int, invite: String? = null): Account =
        account(request("/api/accounts/register", "POST", JSONObject().put("email", email).put("authHash", authHash)
            .put("kdfSalt", kdfSalt).put("kdfIterations", kdfIterations).putOpt("inviteCode", invite)))

    fun login(email: String, authHash: String, totpCode: String? = null): Account =
        account(request("/api/accounts/login", "POST", JSONObject().put("email", email).put("authHash", authHash)
            .putOpt("totpCode", totpCode)))

    /** Returns the new secret's otpauth:// link. */
    fun setupTotp(token: String): String = request("/api/2fa/setup", "POST", token = token).getString("otpauthUrl")
    fun enableTotp(token: String, code: String) {
        request("/api/2fa/enable", "POST", JSONObject().put("code", code), token)
    }
    fun disableTotp(token: String, code: String) {
        request("/api/2fa/disable", "POST", JSONObject().put("code", code), token)
    }

    fun getVault(token: String): RemoteVault = remoteVault(request("/api/sync", token = token))

    fun putVault(token: String, baseRevision: Long, items: List<StoredItem>): Long {
        val rows = JSONArray()
        for (item in items) {
            rows.put(JSONObject().put("id", item.id).put("data", item.data).put("updatedAt", item.updatedAt))
        }
        val body = JSONObject().put("baseRevision", baseRevision).put("items", rows)
        try {
            return request("/api/sync", "PUT", body, token, 45_000).getLong("revision")
        } catch (error: ApiException) {
            if (error.code == "revision_mismatch" && error.data.optJSONArray("items") != null) {
                throw RevisionMismatch(remoteVault(error.data))
            }
            throw error
        }
    }

    /** Adapter for [VaultSync]. */
    fun remote(token: String) = object : VaultRemote {
        override suspend fun get() = getVault(token)
        override suspend fun put(baseRevision: Long, items: List<StoredItem>) = putVault(token, baseRevision, items)
    }

    private fun remoteVault(json: JSONObject): RemoteVault {
        val rows = json.getJSONArray("items")
        return RemoteVault(json.getLong("revision"), (0 until rows.length()).map {
            val row = rows.getJSONObject(it)
            StoredItem(row.getString("id"), row.getString("data"), row.optLong("updatedAt"))
        })
    }

    private fun account(json: JSONObject) = Account(json.getString("token"), json.getString("email"),
        json.getString("kdfSalt"), json.getInt("kdfIterations"), json.optBoolean("totpEnabled"), json.optLong("revision"),
        json.optLong("createdAt"))

    private fun request(
        path: String, method: String = "GET", body: JSONObject? = null, token: String? = null, timeoutMs: Int = 20_000,
    ): JSONObject {
        val connection = URI(baseUrl + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            // Never forward credentials to a redirect target.
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                val bytes = body.toString().toByteArray()
                // Leave streaming mode off: with it, a 401 loses its error body, and
                // with that the "two-factor code required" answer.
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val ok = status in 200..299
            val text = (if (ok) connection.inputStream else connection.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val payload = try {
                if (text.isEmpty()) JSONObject() else JSONObject(text)
            } catch (_: JSONException) {
                throw ApiException("Server returned $status", status, "invalid_response")
            }
            if (!ok) {
                throw ApiException(payload.text("error") ?: "Request failed with status $status", status,
                    payload.text("code") ?: "request_failed", payload)
            }
            return payload
        } catch (_: SocketTimeoutException) {
            throw ApiException("The server took too long to respond", 0, "timeout")
        } catch (_: IOException) {
            throw ApiException("Could not reach the server. Check the URL and your connection.", 0, "network_error")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private val SCHEME = Regex("^https?://", RegexOption.IGNORE_CASE)

        fun normaliseUrl(input: String): String {
            var value = input.trim()
            require(value.isNotEmpty()) { "Server URL is required" }
            if (!SCHEME.containsMatchIn(value)) value = "http://$value"
            value = value.trimEnd('/')
            val host = try { URI(value).host } catch (_: Exception) { null }
            require(!host.isNullOrEmpty()) { "Enter a valid server URL, for example https://vault.example.com" }
            return value
        }
    }
}
