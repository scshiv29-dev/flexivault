package com.shivamchaudhary.flexiauth.vault

import java.text.Collator

data class VaultGroup(val name: String, val items: List<VaultItem>)

/** List, search and grouping rules; mirrors lib/vault/presentation.ts and groups.ts. */
object Presentation {
    private val PROTOCOL = Regex("^https?://")
    private val SPACE = Regex("\\s+")
    private fun collator() = Collator.getInstance().apply { strength = Collator.PRIMARY }

    fun typeLabel(item: VaultItem): String {
        val code = !item.totp?.secret.isNullOrEmpty()
        return when {
            item.passkey != null -> if (code) "Passkey + 2FA" else "Passkey"
            item.type == "card" -> "Card"
            item.type == "note" -> "Secure note"
            item.type == "identity" -> "Identity"
            item.type == "totp" -> "Authenticator"
            else -> if (code) "Login + 2FA" else "Login"
        }
    }

    /** Feather icon name. */
    fun icon(item: VaultItem): String = when (item.type) {
        "card" -> "credit-card"
        "note" -> "file-text"
        "identity" -> "user"
        "totp" -> "hash"
        else -> if (item.totp?.secret.isNullOrEmpty()) "key" else "shield"
    }

    fun subtitle(item: VaultItem): String {
        fun joined(vararg parts: String?) = parts.filterNot { it.isNullOrEmpty() }.joinToString(" · ")
        return when (item.type) {
            "card" -> joined(item.card?.brand, lastFour(item.card?.number)).ifEmpty { "Payment card" }
            "note" -> item.notes.orEmpty().trim().substringBefore('\n').take(70).ifEmpty { "Secure note" }
            "identity" -> item.identity?.fullName.orEmpty().ifEmpty { item.identity?.email.orEmpty() }.ifEmpty { "Identity" }
            "totp" -> joined(item.totp?.issuer, item.totp?.label.orEmpty().ifEmpty { item.username.orEmpty() })
                .ifEmpty { "Authenticator" }
            else -> item.username.orEmpty()
                .ifEmpty { item.passkey?.text("rpId").orEmpty() }
                .ifEmpty { item.urls.firstOrNull(String::isNotBlank).orEmpty().replace(PROTOCOL, "").removeSuffix("/") }
                .ifEmpty { if (item.totp?.secret.isNullOrEmpty()) "Login" else "Login with 2FA" }
        }
    }

    fun lastFour(value: String?): String {
        val clean = value.orEmpty().replace(SPACE, "")
        return if (clean.length > 4) "•••• ${clean.takeLast(4)}" else clean
    }

    fun matches(item: VaultItem, query: String): Boolean {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return true
        val passkey = item.passkey
        return (listOf(item.name, item.username, item.notes, item.folder, item.totp?.issuer, item.totp?.label,
            item.card?.brand, item.card?.holder, item.identity?.fullName, item.identity?.email,
            passkey?.text("rpId"), passkey?.text("userName"), passkey?.text("displayName")) + item.urls)
            .filterNot { it.isNullOrEmpty() }.joinToString(" ").lowercase().contains(needle)
    }

    fun filter(items: List<VaultItem>, category: String, query: String): List<VaultItem> = items.filter { item ->
        item.deletedAt == null && matches(item, query) && when (category) {
            "favorites" -> item.favorite
            "logins" -> item.type == "login"
            "codes" -> !item.totp?.secret.isNullOrEmpty()
            "cards" -> item.type == "card"
            "notes" -> item.type == "note" || item.type == "identity"
            else -> true
        }
    }

    /** Favourites first, then newest. */
    fun sort(items: List<VaultItem>): List<VaultItem> =
        items.sortedWith(compareByDescending<VaultItem> { it.favorite }.thenByDescending { it.updatedAt })

    /** Sections by first letter; favourites lead, so their letters come first. */
    fun alphabetical(items: List<VaultItem>): Map<Char, List<VaultItem>> {
        val collator = collator()
        return items.sortedWith(compareByDescending<VaultItem> { it.favorite }.thenComparator { a, b -> collator.compare(a.name, b.name) })
            .groupBy { item -> item.name.trim().firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#' }
    }

    fun groups(items: List<VaultItem>): List<VaultGroup> {
        val collator = collator()
        return items.filter { it.deletedAt == null && !it.folder.isNullOrBlank() }
            .groupBy { it.folder!!.trim() }.map { VaultGroup(it.key, it.value) }
            .sortedWith(compareByDescending<VaultGroup> { it.items.size }.thenComparator { a, b -> collator.compare(a.name, b.name) })
    }

    fun normaliseGroupName(value: String): String = value.trim().replace(SPACE, " ")
}
