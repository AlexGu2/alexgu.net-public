package com.alexgu.alexphotos

import java.time.Instant
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** What the person typed in the search box, and whether only hearted pictures are wanted. */
data class LibraryFilter(val query: String = "", val favoritesOnly: Boolean = false) {
    val active: Boolean get() = query.isNotBlank() || favoritesOnly
}

/**
 * The entries that match [filter], in their original order. Every word of the search must match something about the
 * picture: its year ("2024"), its month ("june" or "jun"), its folder, its file name, "video" or "photo", or "favorite".
 */
fun filterEntries(
    entries: List<LibraryEntry>,
    filter: LibraryFilter,
    favorites: Set<String>,
    zone: ZoneId,
    locale: Locale,
): List<LibraryEntry> {
    if (!filter.active) return entries
    val words = filter.query.lowercase(locale).split(Regex("\\s+")).filter { it.isNotEmpty() }
    return entries.filter { entry ->
        (!filter.favoritesOnly || entry.key.favoriteKey() in favorites) &&
            words.all { word -> matches(entry, word, favorites, zone, locale) }
    }
}

private val PHOTO_WORDS = setOf("photo", "photos", "picture", "pictures", "image", "images")
private val FAVORITE_WORDS = setOf("favorite", "favorites", "favourite", "favourites", "heart", "hearts")

private fun matches(entry: LibraryEntry, word: String, favorites: Set<String>, zone: ZoneId, locale: Locale): Boolean {
    val taken = Instant.ofEpochMilli(entry.takenAt).atZone(zone)
    return when {
        word.length == 4 && word.all { it.isDigit() } && taken.year.toString() == word -> true
        word == "video" || word == "videos" -> entry.isVideo
        word in PHOTO_WORDS -> !entry.isVideo
        word in FAVORITE_WORDS -> entry.key.favoriteKey() in favorites
        else -> monthMatches(taken.month, word, locale) ||
            entry.folder.orEmpty().lowercase(locale).contains(word) ||
            entry.key.name.lowercase(locale).contains(word)
    }
}

private fun monthMatches(month: Month, word: String, locale: Locale): Boolean {
    if (word.length < 3) return false
    val full = month.getDisplayName(TextStyle.FULL, locale).lowercase(locale)
    val short = month.getDisplayName(TextStyle.SHORT, locale).lowercase(locale)
    return full.startsWith(word) || short == word
}
