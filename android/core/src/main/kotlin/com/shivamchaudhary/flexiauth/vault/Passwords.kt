package com.shivamchaudhary.flexiauth.vault

import java.security.SecureRandom
import kotlin.math.log2

data class PasswordOptions(
    val length: Int = 20, val lowercase: Boolean = true, val uppercase: Boolean = true,
    val numbers: Boolean = true, val symbols: Boolean = true, val excludeAmbiguous: Boolean = true,
)

data class Strength(val score: Int, val label: String, val entropy: Double) {
    /** 0..1, for a progress bar. */
    val fraction: Float get() = (entropy / 110).coerceAtMost(1.0).toFloat()
}

/** Generator and strength estimate; mirrors lib/vault/generator.ts. */
object Passwords {
    private const val AMBIGUOUS = "O0oIl1|"
    private val LABELS = listOf("Very weak", "Weak", "Fair", "Strong", "Excellent")
    private val random = SecureRandom()

    val words: List<String> by lazy {
        Passwords::class.java.getResourceAsStream("/flexivault-words.txt")!!.bufferedReader()
            .useLines { lines -> lines.filter(String::isNotEmpty).toList() }
    }

    fun generate(options: PasswordOptions): String {
        val pools = listOfNotNull(
            "abcdefghijklmnopqrstuvwxyz".takeIf { options.lowercase },
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ".takeIf { options.uppercase },
            "0123456789".takeIf { options.numbers },
            "!@#$%^&*()-_=+[]{};:,.?/".takeIf { options.symbols },
        ).map { pool -> if (options.excludeAmbiguous) pool.filterNot { it in AMBIGUOUS } else pool }
        require(pools.isNotEmpty()) { "Select at least one character set" }
        val all = pools.joinToString("")
        val characters = pools.mapTo(ArrayList()) { it[random.nextInt(it.length)] }
        while (characters.size < options.length) characters.add(all[random.nextInt(all.length)])
        characters.shuffle(random)
        return characters.joinToString("")
    }

    fun passphrase(count: Int = 6, separator: String = "-", capitalize: Boolean = true): String =
        List(count.coerceIn(3, 12)) { words[random.nextInt(words.size)] }
            .joinToString(separator) { if (capitalize) it.replaceFirstChar(Char::uppercaseChar) else it }

    fun strength(password: String): Strength {
        var pool = 0
        if (password.any { it in 'a'..'z' }) pool += 26
        if (password.any { it in 'A'..'Z' }) pool += 26
        if (password.any { it in '0'..'9' }) pool += 10
        if (password.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' }) pool += 32
        val entropy = if (pool == 0) 0.0 else password.length * log2(pool.toDouble())
        return rated(entropy)
    }

    fun passphraseStrength(count: Int): Strength = rated(count * log2(words.size.toDouble()))

    private fun rated(entropy: Double): Strength {
        val score = when { entropy >= 100 -> 4; entropy >= 75 -> 3; entropy >= 50 -> 2; entropy >= 30 -> 1; else -> 0 }
        return Strength(score, LABELS[score], entropy)
    }
}
