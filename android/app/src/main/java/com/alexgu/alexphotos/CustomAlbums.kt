package com.alexgu.alexphotos

/**
 * Albums the person makes by hand. Each holds pictures by their [favoriteKey] (name, size and date), so an album keeps
 * working whether a picture is on the phone, on the server, or both.
 */
data class CustomAlbums(val albums: Map<String, Set<String>> = emptyMap()) {
    /** Adds [keys] to the album called [name], making it if it is new. A blank name changes nothing. */
    fun add(name: String, keys: Collection<String>): CustomAlbums {
        val clean = cleanName(name)
        if (clean.isEmpty()) return this
        return CustomAlbums(albums + (clean to (albums[clean].orEmpty() + keys)))
    }

    fun remove(name: String, keys: Collection<String>): CustomAlbums {
        val left = albums[name] ?: return this
        return CustomAlbums(albums + (name to (left - keys.toSet())))
    }

    fun delete(name: String): CustomAlbums = CustomAlbums(albums - name)

    /** The albums as the Albums screen shows them, newest picture first; an album with no picture left is left out. */
    fun asAlbums(all: List<LibraryEntry>): List<Album> =
        albums
            .map { (name, keys) ->
                Album(FOLDER_PREFIX + name, name, all.filter { it.key.favoriteKey() in keys }.sortedByDescending { it.takenAt })
            }
            .filter { it.entries.isNotEmpty() }
            .sortedByDescending { album -> album.entries.first().takenAt }

    /** One piece of text for keeping the albums in the phone's settings. */
    fun encode(): String =
        albums.entries.joinToString(LINE) { (name, keys) -> name + NAME_END + keys.joinToString(KEY_END.toString()) }

    companion object {
        /** The marker at the start of a custom album's [Album.folder], so it can never be mistaken for a phone folder. */
        const val FOLDER_PREFIX = "mine:"

        // Separators that cleanName removes from names and that a picture's key (name, size and date) never contains.
        private const val NAME_END = '\u001F'
        private const val KEY_END = '\u001E'
        private const val LINE = "\n"

        fun cleanName(typed: String): String = typed.filter { !it.isISOControl() }.trim()

        fun isCustom(album: Album): Boolean = album.folder?.startsWith(FOLDER_PREFIX) == true

        fun decode(text: String?): CustomAlbums {
            if (text.isNullOrEmpty()) return CustomAlbums()
            val albums = LinkedHashMap<String, Set<String>>()
            for (line in text.split(LINE)) {
                val name = line.substringBefore(NAME_END)
                if (name.isEmpty() || NAME_END !in line) continue
                val keys = line.substringAfter(NAME_END).split(KEY_END).filter { it.isNotEmpty() }
                albums[name] = keys.toSet()
            }
            return CustomAlbums(albums)
        }
    }
}
