package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

class LibraryTest {
    private val zone = ZoneOffset.UTC
    private val locale = Locale.US

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun local(id: Long, name: String, takenAt: Long, size: Long = 100, video: Boolean = false) =
        LocalFile(id, FileKey(name, size, takenAt), video)

    private fun server(id: Long, name: String, takenAt: Long, size: Long = 100, preview: Boolean = true) =
        ServerItem(id, name, "image/jpeg", size, takenAt, preview)

    private fun entry(name: String, takenAt: Long) =
        LibraryEntry("L$name", FileKey(name, 1, takenAt), false, 1, null, false)

    @Test
    fun aFileOnBothThePhoneAndTheServerIsOneEntryMarkedBackedUp() {
        val result = mergeLibrary(
            local = listOf(local(1, "a.jpg", at(2026, 10, 1))),
            server = listOf(server(7, "a.jpg", at(2026, 10, 1))),
        )
        val only = result.single()
        assertEquals(1L, only.localId)
        assertEquals(7L, only.serverId)
        assertTrue(only.isOnPhone && only.isBackedUp)
        assertTrue(only.serverHasPreview)
    }

    @Test
    fun filesOnlyOnOneSideStayAndKnowWhereTheyAre() {
        val result = mergeLibrary(
            local = listOf(local(1, "phone-only.jpg", at(2026, 10, 2))),
            server = listOf(server(9, "server-only.jpg", at(2026, 10, 1))),
        )
        assertEquals(listOf("phone-only.jpg", "server-only.jpg"), result.map { it.key.name })
        assertTrue(result[0].isOnPhone && !result[0].isBackedUp)
        assertTrue(!result[1].isOnPhone && result[1].isBackedUp)
    }

    @Test
    fun sameNameButDifferentSizeOrDateAreDifferentPictures() {
        val result = mergeLibrary(
            local = listOf(local(1, "IMG_1.jpg", at(2026, 1, 1), size = 100)),
            server = listOf(
                server(2, "IMG_1.jpg", at(2026, 1, 1), size = 101),
                server(3, "IMG_1.jpg", at(2026, 1, 2), size = 100),
            ),
        )
        assertEquals(3, result.size)
        assertFalse(result.single { it.localId == 1L }.isBackedUp)
    }

    @Test
    fun theLibraryIsNewestFirstAndKeepsAStableOrderForEqualTimes() {
        val same = at(2026, 5, 5)
        val result = mergeLibrary(
            local = listOf(local(1, "old.jpg", at(2020, 1, 1)), local(2, "b.jpg", same), local(3, "a.jpg", same)),
            server = listOf(server(4, "newest.jpg", at(2026, 12, 31))),
        )
        assertEquals(listOf("newest.jpg", "a.jpg", "b.jpg", "old.jpg"), result.map { it.key.name })
        assertEquals(result, mergeLibrary(listOf(local(3, "a.jpg", same), local(2, "b.jpg", same), local(1, "old.jpg", at(2020, 1, 1))), listOf(server(4, "newest.jpg", at(2026, 12, 31)))))
    }

    @Test
    fun anEmptyLibraryMergesToNothing() {
        assertTrue(mergeLibrary(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun daysAreLabelledTodayYesterdayThenDates() {
        val today = LocalDate.of(2026, 10, 23)
        val periods = groupByDay(
            listOf(
                entry("a", at(2026, 10, 23, 18)),
                entry("b", at(2026, 10, 23, 9)),
                entry("c", at(2026, 10, 22)),
                entry("d", at(2026, 9, 3)),
                entry("e", at(2025, 12, 25)),
            ),
            zone, today, locale,
        )
        assertEquals(listOf("Today", "Yesterday", "Thu, Sep 3", "Dec 25, 2025"), periods.map { it.label })
        assertEquals(listOf("a", "b"), periods[0].entries.map { it.key.name })
    }

    @Test
    fun monthsAndYearsGroupEverythingInThem() {
        val entries = listOf(
            entry("a", at(2026, 10, 31)),
            entry("b", at(2026, 10, 1)),
            entry("c", at(2026, 2, 14)),
            entry("d", at(2025, 10, 31)),
        )
        val months = groupByMonth(entries, zone, locale)
        assertEquals(listOf("October 2026", "February 2026", "October 2025"), months.map { it.label })
        assertEquals(2, months[0].entries.size)

        val years = groupByYear(entries, zone)
        assertEquals(listOf("2026", "2025"), years.map { it.label })
        assertEquals(listOf(3, 1), years.map { it.entries.size })
    }

    @Test
    fun theTimeZoneDecidesWhichDayAPictureBelongsTo() {
        val lateEveningUtc = entry("x", at(2026, 10, 23, 23))
        val inTokyo = groupByDay(listOf(lateEveningUtc), ZoneId.of("Asia/Tokyo"), LocalDate.of(2026, 10, 24), locale)
        assertEquals("Today", inTokyo.single().label) // 23:00 UTC is already the 24th in Tokyo
        val inUtc = groupByDay(listOf(lateEveningUtc), zone, LocalDate.of(2026, 10, 24), locale)
        assertEquals("Yesterday", inUtc.single().label)
    }

    @Test
    fun noEntriesMakeNoGroups() {
        assertTrue(groupByDay(emptyList(), zone, LocalDate.of(2026, 1, 1), locale).isEmpty())
        assertTrue(groupByMonth(emptyList(), zone, locale).isEmpty())
        assertTrue(groupByYear(emptyList(), zone).isEmpty())
    }

    @Test
    fun spreadingFingersShowsFewerBiggerPicturesAndPinchingShowsMore() {
        assertEquals(3f, columnsWhilePinching(3, 1f), 0.001f)
        assertEquals(1.5f, columnsWhilePinching(3, 2f), 0.001f) // twice as big: half as many across
        assertEquals(6f, columnsWhilePinching(3, 0.5f), 0.001f)
    }

    @Test
    fun theSmoothColumnCountNeverLeavesTheRangeOfOneToSeven() {
        assertEquals(1f, columnsWhilePinching(3, 10f), 0.001f)
        assertEquals(15f, columnsWhilePinching(5, 0.1f), 0.001f)
        assertEquals(15f, columnsWhilePinching(15, 0.5f), 0.001f)
        assertEquals(1f, columnsWhilePinching(1, 3f), 0.001f)
    }

    @Test
    fun theLayoutRoundsUpSoTheGridIsNeverNarrowerThanTheScreen() {
        assertEquals(4, layoutColumns(3.2f))
        assertEquals(4, layoutColumns(3.6f))
        assertEquals(3, layoutColumns(3.0f))
        assertEquals(3, layoutColumns(3.0004f)) // an exact count must not tip over to the next one
        assertEquals(1, layoutColumns(0.4f))
        assertEquals(9, layoutColumns(8.2f))
        assertEquals(15, layoutColumns(15f))
        assertEquals(15, layoutColumns(20f))
    }

    @Test
    fun theZoomNeverShrinksTheGridBelowTheScreenWidth() {
        var columns = 1f
        while (columns <= 15f) {
            assertTrue("at $columns", layoutColumns(columns) / columns >= 0.999f)
            columns += 0.05f
        }
    }

    @Test
    fun lettingGoSettlesOnTheRestingSizeWithTheClosestPictureSize() {
        assertEquals(3, settleColumns(3.0f))
        assertEquals(3, settleColumns(2.2f))
        assertEquals(1, settleColumns(1.4f)) // closer in picture size to 1 than to 3
        assertEquals(5, settleColumns(4.1f))
        assertEquals(7, settleColumns(6.4f))
        assertEquals(11, settleColumns(10.5f))
        assertEquals(15, settleColumns(14f))
        assertEquals(1, settleColumns(1f))
        assertEquals(15, settleColumns(15f))
    }

    @Test
    fun theSettledSizeIsAlwaysOneOfTheRestingSizes() {
        var columns = 1f
        while (columns <= 15f) {
            assertTrue(settleColumns(columns) in GRID_COLUMN_STEPS)
            columns += 0.1f
        }
    }

    @Test
    fun picturesCanBeTappedUpToElevenAcrossAndNotBeyond() {
        for (columns in listOf(1, 3, 5, 7, 9, 11)) assertTrue("$columns across", canTapPictures(columns))
        for (columns in listOf(12, 13, 15)) assertFalse("$columns across", canTapPictures(columns))
    }

    @Test
    fun theRestingSizesCoverOneToFifteenAcross() {
        assertEquals(listOf(1, 3, 5, 7, 9, 11, 13, 15), GRID_COLUMN_STEPS)
        // Both of the smallest resting sizes are beyond what can be tapped; all the others can be.
        assertEquals(listOf(13, 15), GRID_COLUMN_STEPS.filter { !canTapPictures(it) })
    }

    @Test
    fun theDateLineSummarisesTheRangeShown() {
        assertEquals("Oct 2026", dateRangeLabel(at(2026, 10, 30), at(2026, 10, 1), zone, locale))
        assertEquals("Jul – Oct 2026", dateRangeLabel(at(2026, 10, 30), at(2026, 7, 1), zone, locale))
        assertEquals("Nov 2025 – Feb 2026", dateRangeLabel(at(2026, 2, 3), at(2025, 11, 20), zone, locale))
    }
}
