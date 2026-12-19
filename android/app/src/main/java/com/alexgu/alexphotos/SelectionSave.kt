package com.alexgu.alexphotos

/** What the "Save to Phone" button in the selection bar does when several pictures are chosen. */
object SelectionSave {
    /** The chosen pictures that are only on the server, which are the ones that can be saved to the phone. */
    fun saveable(chosen: List<LibraryEntry>): List<LibraryEntry> = chosen.filter { !it.isOnPhone && it.isBackedUp }

    fun canSave(chosen: List<LibraryEntry>): Boolean = saveable(chosen).isNotEmpty()

    /** The sentence shown when all the saving has finished. */
    fun summary(saved: Int, failed: Int): String = when {
        failed == 0 -> "Saved ${if (saved == 1) "1 picture" else "$saved pictures"} to your phone's gallery."
        saved == 0 -> "None could be saved. Try again when the server is reachable."
        else -> "Saved $saved, but $failed could not be saved. Try again when the server is reachable."
    }
}
