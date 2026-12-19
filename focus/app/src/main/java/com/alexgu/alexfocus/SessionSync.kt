package com.alexgu.alexfocus

/** How a try at sending the saved focus sessions went. */
data class SyncResult(val sent: Int, val problem: Exception?)

object SessionSync {
    /** Sends every session the server does not have yet, oldest first, and stops at the first problem. */
    fun sendPending(store: SessionStore, sink: FocusSink): SyncResult {
        var sent = 0
        for (session in store.pending().sortedBy { it.startedAt }) {
            try {
                sink.sendFocus(session)
            } catch (problem: Exception) {
                return SyncResult(sent, problem)
            }
            store.markUploaded(setOf(session.id))
            sent += 1
        }
        return SyncResult(sent, null)
    }
}
