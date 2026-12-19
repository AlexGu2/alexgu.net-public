package com.alexgu.alexphotos

/**
 * Pictures the person has hidden inside the app. They are remembered by their [favoriteKey], left out of every view of
 * the Library, and shown only in the "Locked" album, which asks for the phone's screen lock first. This hides them
 * inside Alex Photos only: the phone's own gallery and the server still have them.
 */
data class LockedPictures(val keys: Set<String> = emptySet()) {
    fun lock(newKeys: Collection<String>): LockedPictures = LockedPictures(keys + newKeys)

    fun unlock(oldKeys: Collection<String>): LockedPictures = LockedPictures(keys - oldKeys.toSet())

    /** The entries that stay visible in the Library. */
    fun visible(entries: List<LibraryEntry>): List<LibraryEntry> = entries.filter { it.key.favoriteKey() !in keys }

    /** The hidden entries, newest first, for the Locked album. */
    fun hidden(entries: List<LibraryEntry>): List<LibraryEntry> =
        entries.filter { it.key.favoriteKey() in keys }.sortedByDescending { it.takenAt }

    /** The Locked album, or null when nothing is hidden. */
    fun album(entries: List<LibraryEntry>): Album? =
        hidden(entries).takeIf { it.isNotEmpty() }?.let { Album(FOLDER, "Locked", it) }

    fun encode(): String = keys.joinToString(SEPARATOR)

    companion object {
        const val FOLDER = "locked:"
        private const val SEPARATOR = "\n"

        fun isLockedAlbum(album: Album): Boolean = album.folder == FOLDER

        fun decode(text: String?): LockedPictures =
            LockedPictures(text.orEmpty().split(SEPARATOR).filter { it.isNotEmpty() }.toSet())
    }
}
