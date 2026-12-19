package com.alexgu.alexphotos

/** What the "Delete locally" and "Delete on server" buttons may do for the pictures chosen in the library. */
object SelectionDelete {
    /** Delete locally needs at least one chosen picture that is on the phone. */
    fun canDeleteLocally(chosen: List<LibraryEntry>): Boolean = chosen.any { it.isOnPhone }

    /** Deleting from the phone asks first only when a chosen picture would be gone for good: it is not backed up. */
    fun needsLocalConfirmation(chosen: List<LibraryEntry>): Boolean = chosen.any { it.isOnPhone && !it.isBackedUp }

    /** Delete on server needs at least one chosen picture that is backed up. */
    fun canDeleteOnServer(chosen: List<LibraryEntry>): Boolean = chosen.any { it.isBackedUp }
}
