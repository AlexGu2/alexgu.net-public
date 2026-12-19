package com.alexgu.alexphotos

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Pictures taken on today's date in earlier years, for the strip at the top of the Library. */
object OnThisDay {
    const val MOST_SHOWN = 12

    /** The entries from today's month and day in a past year, in their original (newest first) order, at most [MOST_SHOWN]. */
    fun pictures(entries: List<LibraryEntry>, today: LocalDate, zone: ZoneId): List<LibraryEntry> =
        entries
            .filter { entry ->
                val taken = dateOf(entry, zone)
                taken.year < today.year && taken.month == today.month && taken.dayOfMonth == today.dayOfMonth
            }
            .take(MOST_SHOWN)

    private fun dateOf(entry: LibraryEntry, zone: ZoneId): LocalDate = Instant.ofEpochMilli(entry.takenAt).atZone(zone).toLocalDate()

    /** "1 year ago", "5 years ago"; "This year" for a picture from the same year as [today]. */
    fun yearsAgoLabel(entry: LibraryEntry, today: LocalDate, zone: ZoneId): String {
        val years = today.year - dateOf(entry, zone).year
        return when {
            years <= 0 -> "This year"
            years == 1 -> "1 year ago"
            else -> "$years years ago"
        }
    }
}
