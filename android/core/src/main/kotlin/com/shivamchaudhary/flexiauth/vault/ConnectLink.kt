package com.shivamchaudhary.flexiauth.vault

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** QR / deep link that pre-fills sign-in. It never carries the master password. */
data class ConnectLink(val server: String, val email: String? = null, val invite: String? = null) {
    fun build(): String = buildString {
        append("flexivault://connect?server=").append(encode(ServerApi.normaliseUrl(server)))
        email?.trim()?.takeIf(String::isNotEmpty)?.let { append("&email=").append(encode(it.lowercase())) }
        invite?.trim()?.takeIf(String::isNotEmpty)?.let { append("&invite=").append(encode(it)) }
    }

    companion object {
        private val HTTP = Regex("^https?://", RegexOption.IGNORE_CASE)
        private val CONNECT_PATH = Regex("/(connect)?/?$")
        private const val SCHEME = "flexivault://"

        fun parse(raw: String): ConnectLink? = try {
            val text = raw.trim()
            when {
                text.startsWith(SCHEME, ignoreCase = true) -> parseApp(text)
                HTTP.containsMatchIn(text) -> {
                    val uri = URI(text)
                    val path = uri.rawPath.orEmpty().replace(CONNECT_PATH, "")
                    uri.host?.let {
                        ConnectLink(ServerApi.normaliseUrl("${uri.scheme.lowercase()}://${uri.rawAuthority.substringAfterLast('@')}$path"))
                    }
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }

        private fun parseApp(text: String): ConnectLink? {
            val host = text.drop(SCHEME.length).split('/', '?', '#').first()
            if (!host.equals("connect", ignoreCase = true)) return null
            val params = text.substringAfter('?', "").split('&').reversed().associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                    URLDecoder.decode(it.substringAfter('=', ""), "UTF-8").trim()
            }
            fun value(name: String, max: Int) = params[name]?.takeIf { it.isNotEmpty() && it.length <= max }
            val server = value("server", 2048)?.takeIf(HTTP::containsMatchIn) ?: return null
            return ConnectLink(ServerApi.normaliseUrl(server), value("email", 320)?.lowercase(), value("invite", 128))
        }

        private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    }
}
