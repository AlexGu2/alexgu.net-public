package com.alexgu.alexfocus

import java.net.URI

/** Turns what Alex types as the server address into a safe address, or null when it cannot be used. */
object Address {
    private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")

    /**
     * Adds https:// when missing, drops any path and trailing slash, and refuses plain http except to this phone itself
     * (for testing against a server on the same computer over USB).
     */
    fun normalize(typed: String): String? {
        val text = typed.trim()
        if (text.isEmpty()) return null
        val withScheme = if ("://" in text) text else "https://$text"
        val uri = try {
            URI(withScheme)
        } catch (_: Exception) {
            return null
        }
        val host = uri.host?.lowercase() ?: return null
        val scheme = uri.scheme?.lowercase()
        val allowed = scheme == "https" || (scheme == "http" && host in LOCAL_HOSTS)
        if (!allowed || host.isEmpty()) return null
        val port = if (uri.port == -1) "" else ":${uri.port}"
        return "$scheme://$host$port"
    }
}
