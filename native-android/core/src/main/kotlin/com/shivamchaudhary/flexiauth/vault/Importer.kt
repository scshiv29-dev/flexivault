package com.shivamchaudhary.flexiauth.vault

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/** Drafts have a blank id and no timestamps; the repository assigns them. */
data class ImportPreview(
    val format: String,
    val drafts: List<VaultItem>,
    val warnings: List<String>,
    val skipped: Int,
    val totalRows: Int,
)

/** Password-manager exports; mirrors lib/vault/importer.ts. */
object Importer {
    private val ALIASES = mapOf(
        "name" to "name title item_name itemname entry_name",
        "username" to "username user login login_username loginname email username1 username2 username3",
        "password" to "password pass login_password password1",
        "url" to "url uri login_uri login_url website web_site site_url urls",
        "notes" to "notes note comments comment extra description",
        "folder" to "folder group grouping collection category vault tags",
        "favorite" to "favorite fav starred",
        "type" to "type item_type itemtype kind",
        "totp" to "totp otp otpauth login_totp otpsecret otp_secret one_time_password onetimepassword",
        "cardNumber" to "card_number cardnumber number card_num",
        "cardHolder" to "card_holder cardholder cardholdername card_holder_name holder name_on_card",
        "cardExpiry" to "expiry expiration expirydate expiry_date expiration_date exp_month",
        "cardCvv" to "cvv cvc security_code securitycode code",
        "cardBrand" to "brand card_brand cardtype card_type",
        "fullName" to "full_name fullname identity_name legal_name",
        "phone" to "phone phone_number phonenumber",
        "address" to "address street_address",
        "company" to "company organization organisation",
        "passport" to "passport passport_number passportnumber",
    ).mapValues { it.value.split(" ") }

    private val NON_KEY = Regex("[^a-z0-9]+")
    private val TRUE = Regex("^(1|true|yes|y|favorite|starred)$", RegexOption.IGNORE_CASE)
    private val LINE = Regex("\r?\n")

    fun import(filename: String, text: String): ImportPreview {
        val start = text.trimStart('\ufeff', ' ', '\t', '\r', '\n')
        return if (filename.lowercase().endsWith(".json") || start.startsWith("[") || start.startsWith("{")) {
            importJson(text)
        } else {
            importCsv(text)
        }
    }

    fun importCsv(text: String): ImportPreview {
        val records = parseDelimited(text)
        require(records.isNotEmpty()) { "The file is empty or has no header row." }
        val headers = records[0].map(::normaliseKey)
        val warnings = ArrayList<String>()
        val rows = records.drop(1)
        val drafts = rows.mapIndexedNotNull { index, record ->
            val row = HashMap<String, String>()
            headers.forEachIndexed { column, header -> row[header] = record.getOrElse(column) { "" } }
            draft(row, warnings, index)
        }
        return ImportPreview(csvFormat(headers.toSet()), drafts, warnings, rows.size - drafts.size, rows.size)
    }

    fun importJson(text: String): ImportPreview {
        val parsed = try {
            JSONTokener(text.removePrefix("\ufeff")).nextValue()
        } catch (_: JSONException) {
            throw IllegalArgumentException("That file is not valid JSON.")
        }
        val root = parsed as? JSONObject
        require(root?.opt("encrypted") != true) {
            "This Bitwarden export is encrypted. Export again with the unencrypted .json format."
        }
        val items = requireNotNull(parsed as? JSONArray ?: root?.optJSONArray("items")) {
            "Expected a JSON array or a Bitwarden export with an “items” array."
        }
        // Personal exports list folders; organisation exports list collections.
        val groups = root?.optJSONArray("folders") ?: root?.optJSONArray("collections")
        val folders = HashMap<String, String>()
        if (groups != null) for (index in 0 until groups.length()) {
            val entry = groups.optJSONObject(index) ?: continue
            folders[entry.text("id") ?: continue] = entry.text("name") ?: continue
        }
        val warnings = ArrayList<String>()
        val drafts = (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            if (groups != null) bitwarden(item, folders, warnings, index) else generic(item, index)
        }
        return ImportPreview(
            if (groups != null) "bitwarden-json" else "generic-json",
            drafts, warnings, items.length() - drafts.size, items.length(),
        )
    }

    private fun normaliseKey(value: String) = value.trim().lowercase().replace(NON_KEY, "_").trim('_')

    private fun find(row: Map<String, String>, field: String): String =
        ALIASES.getValue(field).firstNotNullOfOrNull { row[it]?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()

    private fun parseDelimited(text: String): List<List<String>> {
        var source = text.removePrefix("\ufeff")
        val lines = source.split(LINE)
        val first = lines.first()
        val delimiter: Char
        if (first.length > 4 && first.startsWith("sep=", ignoreCase = true)) {
            delimiter = first[4]
            source = source.substringAfter("\n", "")
        } else {
            val sample = lines.firstOrNull { it.isNotBlank() }.orEmpty()
            delimiter = listOf(',', ';', '\t').maxByOrNull { countUnquoted(sample, it) }!!
        }

        val records = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        fun endField() { row.add(field.toString()); field.setLength(0) }
        fun endRow() {
            endField()
            if (row.any(String::isNotBlank)) records.add(row)
            row = ArrayList()
        }
        var index = 0
        while (index < source.length) {
            val char = source[index]
            when {
                quoted && char == '"' && source.getOrNull(index + 1) == '"' -> { field.append('"'); index++ }
                quoted && char == '"' -> quoted = false
                quoted -> field.append(char)
                char == '"' && field.isEmpty() -> quoted = true
                char == delimiter -> endField()
                char == '\n' -> endRow()
                char != '\r' -> field.append(char)
            }
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return records
    }

    private fun countUnquoted(value: String, needle: Char): Int {
        var quoted = false
        return value.count { char ->
            if (char == '"') quoted = !quoted
            !quoted && char == needle
        }
    }

    private fun csvFormat(keys: Set<String>): String = when {
        "login_uri" in keys || "login_password" in keys || "folder" in keys -> "bitwarden-csv"
        "otpauth" in keys || "archived" in keys -> "1password-csv"
        "grouping" in keys -> "lastpass-csv"
        "otpsecret" in keys || "category" in keys -> "dashlane-csv"
        keys.containsAll(listOf("group", "title", "url", "notes")) -> "keepass-csv"
        keys.containsAll(listOf("name", "url", "username", "password", "note")) -> "chrome-csv"
        else -> "generic-csv"
    }

    private fun type(value: String): String? = when (value.trim().lowercase()) {
        "1", "login", "password", "credential", "credentials" -> "login"
        "2", "note", "secure note", "securenote" -> "note"
        "3", "card", "credit card", "payment card" -> "card"
        "4", "identity", "id" -> "identity"
        "totp", "authenticator", "otp" -> "totp"
        else -> null
    }

    private fun totp(row: Map<String, String>, name: String, username: String): TotpConfig? {
        val raw = find(row, "totp")
        if (OtpAuth.isOtpAuthUrl(raw)) {
            return try { OtpAuth.parse(raw) } catch (_: IllegalArgumentException) { null }
        }
        if (!Otp.isValidBase32(raw)) return null
        fun bounded(key: String, fallback: Int, range: IntRange): Int =
            Regex("^[+-]?\\d+").find(row[key].orEmpty().trim())?.value?.toIntOrNull()?.coerceIn(range) ?: fallback
        return TotpConfig(Otp.normaliseBase32(raw), OtpAuth.algorithm(row["algorithm"]),
            bounded("digits", 6, 6..8), bounded("period", 30, 10..300), name, username.ifEmpty { name })
    }

    private fun draft(row: Map<String, String>, warnings: MutableList<String>, index: Int): VaultItem? {
        val name = find(row, "name")
        val username = find(row, "username")
        val password = find(row, "password")
        val url = find(row, "url")
        val notes = find(row, "notes")
        val number = find(row, "cardNumber")
        val holder = find(row, "cardHolder")
        val brand = find(row, "cardBrand")
        val type = type(find(row, "type")) ?: when {
            number.isNotEmpty() || holder.isNotEmpty() -> "card"
            password.isNotEmpty() || username.isNotEmpty() || url.isNotEmpty() -> "login"
            notes.isNotEmpty() -> "note"
            else -> return null
        }
        val display = name.ifEmpty {
            when (type) {
                "card" -> brand.ifEmpty { holder }.ifEmpty { "Imported card" }
                "note" -> notes.substringBefore('\n').take(80).ifEmpty { "Imported note ${index + 1}" }
                else -> username.ifEmpty { url }.ifEmpty { "Imported login ${index + 1}" }
            }
        }
        val totp = totp(row, display, username)
        if (totp == null && find(row, "totp").isNotEmpty()) {
            warnings.add("Row ${index + 2}: the authenticator secret for “$display” is not valid and was skipped.")
        }
        return VaultItem(
            id = "", type = type, name = display,
            username = username.orNull(), password = password.orNull(),
            urls = url.split(LINE).map(String::trim).filter(String::isNotEmpty),
            notes = notes, folder = find(row, "folder").orNull(),
            favorite = TRUE.matches(find(row, "favorite")), totp = totp,
            card = if (type != "card") null else CardDetails(number.orNull(), holder.orNull(),
                find(row, "cardExpiry").orNull(), find(row, "cardCvv").orNull(), brand.orNull()),
            identity = if (type != "identity") null else IdentityDetails(
                find(row, "fullName").ifEmpty { name }.orNull(), username.orNull(), find(row, "phone").orNull(),
                find(row, "address").orNull(), find(row, "company").orNull(), find(row, "passport").orNull()),
        )
    }

    private fun bitwarden(
        item: JSONObject, folders: Map<String, String>, warnings: MutableList<String>, index: Int,
    ): VaultItem? {
        val name = item.text("name").orEmpty().trim()
        val notes = item.text("notes").orEmpty().trim()
        val folderId = item.text("folderId") ?: item.strings("collectionIds").firstOrNull()
        val base = VaultItem(
            id = "", type = "login", name = name, notes = notes,
            folder = (folders[folderId]?.orNull() ?: item.text("folder")?.trim()).orNull(),
            favorite = item.optBoolean("favorite", false),
        )
        when (item.optInt("type", 1)) {
            2 -> return if (name.isEmpty() && notes.isEmpty()) null else base.copy(type = "note",
                name = name.ifEmpty { notes.substringBefore('\n').take(80) })
            3 -> {
                val card = item.optJSONObject("card") ?: JSONObject()
                val expiry = listOfNotNull(card.text("expMonth").orNull(), card.text("expYear").orNull())
                return base.copy(type = "card",
                    name = name.ifEmpty { card.text("brand").orNull() ?: "Imported card" },
                    card = CardDetails(card.text("number").orNull(), card.text("cardholderName").orNull(),
                        expiry.joinToString("/").orNull(), card.text("code").orNull(), card.text("brand").orNull()))
            }
            4 -> {
                val identity = item.optJSONObject("identity") ?: JSONObject()
                fun joined(separator: String, vararg keys: String) =
                    keys.mapNotNull { identity.text(it)?.trim().orNull() }.joinToString(separator)
                val fullName = identity.text("fullName")?.trim().orNull()
                    ?: joined(" ", "title", "firstName", "middleName", "lastName")
                return base.copy(type = "identity", name = name.ifEmpty { fullName }.ifEmpty { "Imported identity" },
                    identity = IdentityDetails(fullName.orNull(), identity.text("email").orNull(),
                        identity.text("phone").orNull(),
                        joined(", ", "address1", "address2", "address3", "city", "state", "postalCode", "country").orNull(),
                        identity.text("company").orNull(), identity.text("passportNumber").orNull()))
            }
        }
        val login = item.optJSONObject("login") ?: JSONObject()
        val username = login.text("username").orEmpty()
        val rawTotp = login.text("totp").orEmpty().trim()
        val totp = totp(mapOf("totp" to rawTotp), name.ifEmpty { "Authenticator" }, username)
        if (rawTotp.isNotEmpty() && totp == null) {
            warnings.add("Item ${index + 1}: the authenticator secret for “$name” is not valid.")
        }
        return base.copy(name = name.ifEmpty { username }.ifEmpty { "Imported login" },
            username = username.orNull(), password = login.text("password").orNull(), urls = uris(login), totp = totp)
    }

    private fun generic(item: JSONObject, index: Int): VaultItem? {
        val row = HashMap<String, String>()
        for (key in item.keys()) {
            val value = item.get(key)
            if (value == JSONObject.NULL || value is JSONObject || value is JSONArray) continue
            row[normaliseKey(key)] = value.toString()
        }
        val login = item.optJSONObject("login")
        if (login != null && login.length() > 0) {
            (login.text("username").orNull() ?: login.text("user").orNull())?.let { row["username"] = it }
            login.text("password").orNull()?.let { row["password"] = it }
            login.text("totp").orNull()?.let { row["totp"] = it }
            if (row["url"].isNullOrEmpty()) uris(login).firstOrNull()?.let { row["url"] = it }
        }
        return draft(row, ArrayList(), index)
    }

    private fun uris(login: JSONObject): List<String> {
        val uris = login.optJSONArray("uris") ?: return emptyList()
        return (0 until uris.length()).mapNotNull { uris.optJSONObject(it)?.text("uri")?.trim().orNull() }
    }

    private fun String?.orNull(): String? = this?.takeIf(String::isNotEmpty)
}
