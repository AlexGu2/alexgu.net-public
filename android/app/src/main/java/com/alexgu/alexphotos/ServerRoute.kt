package com.alexgu.alexphotos

import java.io.IOException

/** True if a server answers at [address] within a moment; false for an empty address or when nothing answers. */
fun privateAddressAnswers(address: String, timeoutMilliseconds: Int = ServerRoute.PROBE_TIMEOUT_MILLISECONDS): Boolean {
    if (address.isEmpty()) return false
    return try {
        ServerClient(address, connectTimeoutMilliseconds = timeoutMilliseconds, readTimeoutMilliseconds = timeoutMilliseconds)
            .health()
        true
    } catch (_: IOException) {
        false
    }
}

/** The private address when it is set and answering, otherwise the regular one. */
fun routedAddress(regular: String, private: String, privateAnswers: Boolean): String =
    if (privateAnswers && private.isNotEmpty()) private else regular

/**
 * Which of the server's two addresses to use. The regular one goes through the internet and works everywhere. The
 * optional private one (the server's address inside a WireGuard tunnel) is used only while it answers, so with the
 * tunnel off, or at a place it cannot reach, everything carries on through the regular address.
 */
object ServerRoute {
    const val PROBE_TIMEOUT_MILLISECONDS = 1_500
    private const val RECHECK_AFTER_MILLISECONDS = 60_000L

    @Volatile
    private var privateAnswers = false

    @Volatile
    private var checkedAt = 0L

    /** The address to use now. Quick: it never touches the network, so it is safe to call anywhere. */
    fun address(settings: AppSettings): String = routedAddress(settings.serverAddress, settings.privateAddress, privateAnswers)

    /** Whether [address] is the private one right now. */
    fun isPrivate(settings: AppSettings): Boolean = address(settings) != settings.serverAddress

    /**
     * Asks the private address whether it answers. Waits for the network, so call it off the main thread. Answers
     * are remembered for a minute unless [force] is true.
     */
    fun refresh(settings: AppSettings, force: Boolean = false) {
        val privateAddress = settings.privateAddress
        if (privateAddress.isEmpty()) {
            privateAnswers = false
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - checkedAt < RECHECK_AFTER_MILLISECONDS) return
        privateAnswers = privateAddressAnswers(privateAddress)
        checkedAt = now
    }

    /** Forgets what was learned, for example after the private address was changed. */
    fun forget() {
        privateAnswers = false
        checkedAt = 0L
    }
}
