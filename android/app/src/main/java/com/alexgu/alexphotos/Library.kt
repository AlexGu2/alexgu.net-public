package com.alexgu.alexphotos

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln

/** A photo or video that is on this phone, reduced to what merging needs. */
data class LocalFile(val id: Long, val key: FileKey, val isVideo: Boolean, val folder: String? = null)

/** One picture or video in the library, wherever it lives: on the phone, on the server, or both. */
data class LibraryEntry(
    /** Stable between refreshes, so lists keep their place. */
    val id: String,
    val key: FileKey,
    val isVideo: Boolean,
    /** The phone's own id for it, when it is on this phone. */
    val localId: Long?,
    /** The server's id for it, when it has been backed up. */
    val serverId: Long?,
    val serverHasPreview: Boolean,
    /** The folder it is (or was) in on the phone, when that is known. */
    val folder: String? = null,
) {
    val takenAt: Long get() = key.takenAt
    val isOnPhone: Boolean get() = localId != null
    val isBackedUp: Boolean get() = serverId != null
}

/**
 * Combines what is on the phone with what is on the server into one list, newest first. A file counts as the same
 * picture when its name, size and date match, which is also how the app decides something is already backed up.
 */
fun mergeLibrary(local: List<LocalFile>, server: List<ServerItem>): List<LibraryEntry> {
    val serverByKey = LinkedHashMap<FileKey, ServerItem>()
    for (item in server) serverByKey.putIfAbsent(item.key(), item)

    val matched = HashSet<FileKey>()
    val entries = ArrayList<LibraryEntry>(local.size + server.size)
    for (file in local) {
        val onServer = serverByKey[file.key]
        if (onServer != null) matched += file.key
        entries += LibraryEntry(
            id = "L${file.id}",
            key = file.key,
            isVideo = file.isVideo,
            localId = file.id,
            serverId = onServer?.id,
            serverHasPreview = onServer?.hasThumbnail ?: false,
            folder = file.folder ?: onServer?.folder,
        )
    }
    for ((key, item) in serverByKey) {
        if (key in matched) continue
        entries += LibraryEntry("S${item.id}", key, item.isVideo, null, item.id, item.hasThumbnail, item.folder)
    }
    return entries.sortedWith(compareByDescending<LibraryEntry> { it.takenAt }.thenByDescending { it.id })
}

/** The four views of the library, from broadest to most detailed. */
enum class LibraryZoom(val label: String) {
    YEARS("Years"),
    MONTHS("Months"),
    DAYS("Days"),
    ALL("All"),

    /** A list of folders rather than a grid of pictures; opening one shows just its pictures. */
    ALBUMS("Albums"),
}

/** The pictures from one folder, newest first. [folder] is null for pictures whose folder is not known. */
data class Album(val folder: String?, val name: String, val entries: List<LibraryEntry>)

/** The last part of a folder path: "DCIM/Camera/" is "Camera". */
fun albumName(folder: String?): String =
    folder?.trim('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() } ?: "Other"

/**
 * Groups a library by folder, the folder with the newest picture first. Two folders with the same last name (such as
 * DCIM/Screenshots and Pictures/Screenshots) are told apart by their whole path.
 */
fun groupByAlbum(entries: List<LibraryEntry>): List<Album> {
    val groups = LinkedHashMap<String?, MutableList<LibraryEntry>>()
    for (entry in entries) groups.getOrPut(entry.folder) { mutableListOf() }.add(entry)
    val sameName = groups.keys.groupBy { albumName(it) }
    return groups
        .map { (folder, members) ->
            val shared = (sameName[albumName(folder)]?.size ?: 0) > 1
            Album(folder, if (shared && folder != null) folder.trim('/') else albumName(folder), members)
        }
        .sortedByDescending { album -> album.entries.maxOf { it.takenAt } }
}

/** A stretch of time (a day, month or year) and the entries in it, newest first. */
data class Period(val label: String, val entries: List<LibraryEntry>)

private fun dateOf(entry: LibraryEntry, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(entry.takenAt).atZone(zone).toLocalDate()

private fun <K> groupInOrder(entries: List<LibraryEntry>, keyOf: (LibraryEntry) -> K, labelOf: (K) -> String): List<Period> {
    val groups = LinkedHashMap<K, MutableList<LibraryEntry>>()
    for (entry in entries) groups.getOrPut(keyOf(entry)) { mutableListOf() }.add(entry)
    return groups.map { (key, members) -> Period(labelOf(key), members) }
}

/** "Today", "Yesterday", or a date such as "Fri, Oct 23" (with the year when it is not this year). */
fun dayLabel(date: LocalDate, today: LocalDate, locale: Locale): String = when {
    date == today -> "Today"
    date == today.minusDays(1) -> "Yesterday"
    date.year == today.year -> DateTimeFormatter.ofPattern("EEE, MMM d", locale).format(date)
    else -> DateTimeFormatter.ofPattern("MMM d, yyyy", locale).format(date)
}

/** For example "6:53 PM". */
fun timeLabel(millis: Long, zone: ZoneId, locale: Locale): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(Instant.ofEpochMilli(millis).atZone(zone))

fun groupByDay(entries: List<LibraryEntry>, zone: ZoneId, today: LocalDate, locale: Locale): List<Period> =
    groupInOrder(entries, { dateOf(it, zone) }) { date -> dayLabel(date, today, locale) }

/** For example "October 2026". */
fun groupByMonth(entries: List<LibraryEntry>, zone: ZoneId, locale: Locale): List<Period> {
    val format = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
    return groupInOrder(entries, { dateOf(it, zone).withDayOfMonth(1) }) { format.format(it) }
}

/** For example "2026". */
fun groupByYear(entries: List<LibraryEntry>, zone: ZoneId): List<Period> =
    groupInOrder(entries, { dateOf(it, zone).year }) { it.toString() }

/** The column counts the grid comes to rest on, from one big picture to many small ones. */
val GRID_COLUMN_STEPS = listOf(1, 3, 5, 7, 9, 11, 13, 15)

private const val FEWEST_COLUMNS = 1
private const val MOST_COLUMNS = 15

/** Past this many columns the pictures are too small to aim at, so tapping them does nothing. */
const val MOST_COLUMNS_TO_TAP = 11

fun canTapPictures(columns: Int): Boolean = columns <= MOST_COLUMNS_TO_TAP

/**
 * While two fingers pinch, the grid is a smooth zoom of how many pictures fit across. Spreading the fingers
 * ([zoom] above 1) makes pictures bigger, so fewer fit across; pinching together makes them smaller.
 * [startColumns] is the count the pinch began from.
 */
fun columnsWhilePinching(startColumns: Int, zoom: Float): Float =
    (startColumns / zoom).coerceIn(FEWEST_COLUMNS.toFloat(), MOST_COLUMNS.toFloat())

/**
 * The whole number of columns to lay the grid out in while pinching, rounded up so the grid is always at least as
 * wide as the screen: the zoom then enlarges it a little and the overflow is off-screen, instead of leaving blank
 * margins at the sides. A tiny allowance keeps an exact count such as 3.0 from being rounded up to 4.
 */
fun layoutColumns(smoothColumns: Float): Int =
    ceil(smoothColumns - COLUMN_ROUNDING_ALLOWANCE).toInt().coerceIn(FEWEST_COLUMNS, MOST_COLUMNS)

private const val COLUMN_ROUNDING_ALLOWANCE = 0.001f

/** The resting column count, one of [GRID_COLUMN_STEPS], whose picture size is closest to [smoothColumns]. */
fun settleColumns(smoothColumns: Float): Int = GRID_COLUMN_STEPS.minBy { abs(ln(it / smoothColumns)) }

/** The date line for the top of the screen, such as "Oct 2026" or "Jul – Oct 2026", from the newest to the oldest shown. */
fun dateRangeLabel(newest: Long, oldest: Long, zone: ZoneId, locale: Locale): String {
    val monthAndYear = DateTimeFormatter.ofPattern("MMM yyyy", locale)
    val month = DateTimeFormatter.ofPattern("MMM", locale)
    val high = Instant.ofEpochMilli(newest).atZone(zone).toLocalDate()
    val low = Instant.ofEpochMilli(oldest).atZone(zone).toLocalDate()
    return when {
        high.year == low.year && high.month == low.month -> monthAndYear.format(high)
        high.year == low.year -> "${month.format(low)} – ${monthAndYear.format(high)}"
        else -> "${monthAndYear.format(low)} – ${monthAndYear.format(high)}"
    }
}
