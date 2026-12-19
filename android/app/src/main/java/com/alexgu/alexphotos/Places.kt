package com.alexgu.alexphotos

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/** Where a picture was taken, in degrees. */
data class LatLon(val latitude: Double, val longitude: Double)

/**
 * Groups pictures by where they were taken. Locations are read from the pictures' own files while they are on the phone
 * and remembered (by [favoriteKey]), so a picture keeps its place after it has been removed from the phone.
 */
object Places {
    /** Pictures within about this many degrees of each other (roughly 25 km) count as the same place. */
    const val CELL_DEGREES = 0.25

    /** The grid square a location falls in, written as the square's centre, such as "48.88,2.38". */
    fun cellOf(location: LatLon): String {
        fun centre(degrees: Double) = floor(degrees / CELL_DEGREES) * CELL_DEGREES + CELL_DEGREES / 2
        return String.format(Locale.US, "%.2f,%.2f", centre(location.latitude), centre(location.longitude))
    }

    /** A name for a place nobody has named yet, such as "Near 48.9°N, 2.4°E". */
    fun fallbackName(cell: String): String {
        val (latitude, longitude) = cell.split(',').map { it.toDouble() }
        val north = if (latitude >= 0) "N" else "S"
        val east = if (longitude >= 0) "E" else "W"
        return String.format(Locale.US, "Near %.1f\u00B0%s, %.1f\u00B0%s", abs(latitude), north, abs(longitude), east)
    }

    /**
     * One album per place, the place with the most pictures first. [names] holds the real place names found so far,
     * by cell; pictures without a known location are left out.
     */
    fun albums(
        entries: List<LibraryEntry>,
        locations: Map<String, LatLon>,
        names: Map<String, String>,
    ): List<Album> {
        val byCell = LinkedHashMap<String, MutableList<LibraryEntry>>()
        for (entry in entries.sortedByDescending { it.takenAt }) {
            val location = locations[entry.key.favoriteKey()] ?: continue
            byCell.getOrPut(cellOf(location)) { mutableListOf() }.add(entry)
        }
        return byCell
            .map { (cell, members) -> Album(FOLDER_PREFIX + cell, PIN + (names[cell] ?: fallbackName(cell)), members) }
            .sortedWith(compareByDescending<Album> { it.entries.size }.thenByDescending { it.entries.first().takenAt })
    }

    private const val PIN = "\uD83D\uDCCD "
    private const val SEPARATOR = '\u001F'

    const val FOLDER_PREFIX = "place:"

    fun isPlace(album: Album): Boolean = album.folder?.startsWith(FOLDER_PREFIX) == true

    fun encodeLocations(locations: Map<String, LatLon>): String =
        locations.entries.joinToString("\n") { (key, place) -> "$key$SEPARATOR${place.latitude}$SEPARATOR${place.longitude}" }

    fun decodeLocations(text: String?): Map<String, LatLon> {
        val found = LinkedHashMap<String, LatLon>()
        for (line in text.orEmpty().split('\n')) {
            val parts = line.split(SEPARATOR)
            if (parts.size != 3) continue
            val latitude = parts[1].toDoubleOrNull() ?: continue
            val longitude = parts[2].toDoubleOrNull() ?: continue
            found[parts[0]] = LatLon(latitude, longitude)
        }
        return found
    }
}
