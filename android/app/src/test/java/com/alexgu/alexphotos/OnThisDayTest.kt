package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class OnThisDayTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 11, 5)

    private fun entry(id: String, year: Int, month: Int, day: Int): LibraryEntry {
        val takenAt = LocalDate.of(year, month, day).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        return LibraryEntry(id, FileKey("$id.jpg", 1L, takenAt), false, 1L, null, false)
    }

    @Test
    fun onlySameMonthAndDayFromEarlierYearsAreChosen() {
        val entries = listOf(
            entry("today", 2026, 11, 5),
            entry("lastYear", 2025, 11, 5),
            entry("otherDay", 2025, 11, 6),
            entry("otherMonth", 2024, 10, 5),
            entry("twoYears", 2024, 11, 5),
        )

        assertEquals(listOf("lastYear", "twoYears"), OnThisDay.pictures(entries, today, zone).map { it.id })
    }

    @Test
    fun nothingMatchingGivesAnEmptyList() {
        assertEquals(emptyList<LibraryEntry>(), OnThisDay.pictures(listOf(entry("a", 2025, 3, 1)), today, zone))
        assertEquals(emptyList<LibraryEntry>(), OnThisDay.pictures(emptyList(), today, zone))
    }

    @Test
    fun noMoreThanTheLimitIsReturned() {
        val many = (1..30).map { entry("p$it", 2020, 11, 5) }
        assertEquals(OnThisDay.MOST_SHOWN, OnThisDay.pictures(many, today, zone).size)
    }

    @Test
    fun theLabelSaysHowManyYearsAgo() {
        assertEquals("1 year ago", OnThisDay.yearsAgoLabel(entry("a", 2025, 11, 5), today, zone))
        assertEquals("5 years ago", OnThisDay.yearsAgoLabel(entry("b", 2021, 11, 5), today, zone))
        assertEquals("This year", OnThisDay.yearsAgoLabel(entry("c", 2026, 11, 5), today, zone))
    }
}
