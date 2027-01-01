package com.shivamchaudhary.flexiauth.vault

/** Vault health; mirrors lib/vault/security.ts. */
data class SecurityReport(
    val score: Int, val label: String, val totalLogins: Int, val weak: List<VaultItem>,
    val reused: List<List<VaultItem>>, val missing2fa: List<VaultItem>, val stale: List<VaultItem>,
) {
    val suggestions: List<String> get() {
        fun plural(count: Int, one: String, many: String) = if (count == 1) one else many
        return listOfNotNull(
            weak.size.takeIf { it > 0 }?.let { "Replace $it weak ${plural(it, "password", "passwords")} with generated ones." },
            reused.size.takeIf { it > 0 }?.let { "$it ${plural(it, "password is", "passwords are")} reused across accounts." },
            missing2fa.size.takeIf { it > 0 }?.let { "Add two-factor authentication to $it ${plural(it, "login", "logins")}." },
            stale.size.takeIf { it > 0 }?.let { "Rotate $it older ${plural(it, "password", "passwords")}." },
        ).ifEmpty { listOf("Your vault looks healthy. Keep using unique passwords and 2FA.") }
    }

    companion object {
        private const val YEAR_MS = 365L * 24 * 60 * 60 * 1000

        fun analyse(items: List<VaultItem>, now: Long = System.currentTimeMillis()): SecurityReport {
            val logins = items.filter { it.deletedAt == null && it.type == "login" && !it.password.isNullOrEmpty() }
            val weak = logins.filter { Passwords.strength(it.password!!).score <= 1 }
            val reused = logins.filter { it.password!!.length >= 4 }.groupBy { it.password }.values.filter { it.size > 1 }
            val missing = logins.filter { it.totp?.secret.isNullOrEmpty() }
            val stale = logins.filter { it.updatedAt < now - YEAR_MS }
            var score = 100
            if (logins.isNotEmpty()) {
                fun share(part: List<*>, weight: Int) = Math.round(part.size.toDouble() / logins.size * weight).toInt()
                score -= share(weak, 40)
                if (reused.isNotEmpty()) score -= minOf(25, 10 + reused.size * 5)
                score -= share(missing, 20)
                score -= share(stale, 10)
            }
            score = score.coerceIn(0, 100)
            val label = when {
                score >= 85 -> "Locked down"
                score >= 65 -> "Looking good"
                score >= 40 -> "Needs attention"
                else -> "At risk"
            }
            return SecurityReport(score, label, logins.size, weak, reused, missing, stale)
        }
    }
}
