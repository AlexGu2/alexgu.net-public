package com.alexgu.alexphotos

import java.net.URI

object ServerAddress {
    const val DEFAULT_PORT = 8080

    /**
     * Turns what a person typed, such as "192.168.1.20", into a full address like
     * "http://192.168.1.20:8080". Returns null when it cannot be an address.
     */
    fun normalize(typed: String): String? {
        val text = typed.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val hasScheme = text.contains("://")
        val uri = try {
            URI(if (hasScheme) text else "http://$text")
        } catch (_: Exception) {
            return null
        }
        val host = uri.host
        if (host.isNullOrEmpty() || (uri.scheme != "http" && uri.scheme != "https")) return null
        if (!(uri.path.isNullOrEmpty() || uri.path == "/") || uri.query != null) return null
        val port = when {
            uri.port != -1 -> uri.port
            hasScheme -> null
            else -> DEFAULT_PORT
        }
        return "${uri.scheme}://$host" + (port?.let { ":$it" } ?: "")
    }
}
