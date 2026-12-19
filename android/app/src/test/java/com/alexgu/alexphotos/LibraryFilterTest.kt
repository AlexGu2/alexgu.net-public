package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class LibraryFilterTest {
    private val zone = ZoneOffset.UTC

    private fun entry(id: String, name: String, year: Int, month: Int, video: Boolean = false, folder: String? = null): LibraryEntry {
        val takenAt = LocalDate.of(year, month, 10).atStartOfDay(zone).toInstant().toEpochMilli()
        return LibraryEntry(id, FileKey(name, 1L, takenAt), video, 1L, null, false, folder)
    }

    private val juneBeach = entry("a", "IMG_1.jpg", 2024, 6, folder = "DCIM/Camera/")
    private val juneVideo = entry("b", "clip.mp4", 2024, 6, video = true, folder = "DCIM/Camera/")
    private val decemberSnow = entry("c", "snow.jpg", 2023, 12, folder = "Pictures/Screenshots/")
    private val all = listOf(juneBeach, juneVideo, decemberSnow)

    private fun search(query: String, favoritesOnly: Boolean = false, favorites: Set<String> = emptySet()) =
        filterEntries(all, LibraryFilter(query, favoritesOnly), favorites, zone, Locale.ENGLISH).map { it.id }

    @Test
    fun noFilterKeepsEverythingInOrder() {
        assertEquals(listOf("a", "b", "c"), search(""))
        assertEquals(listOf("a", "b", "c"), search("   "))
    }

    @Test
    fun aYearFindsThatYearsPictures() {
        assertEquals(listOf("a", "b"), search("2024"))
        assertEquals(listOf("c"), search("2023"))
    }

    @Test
    fun aMonthNameFullOrShortFindsThatMonth() {
        assertEquals(listOf("a", "b"), search("june"))
        assertEquals(listOf("a", "b"), search("Jun"))
        assertEquals(listOf("c"), search("DEC"))
    }

    @Test
    fun monthAndYearTogetherNarrowTheResult() {
        assertEquals(listOf("a", "b"), search("June 2024"))
        assertEquals(emptyList<String>(), search("June 2023"))
    }

    @Test
    fun videoAndPhotoWordsPickTheKindOfPicture() {
        assertEquals(listOf("b"), search("videos"))
        assertEquals(listOf("a", "c"), search("photos"))
        assertEquals(listOf("b"), search("june video"))
    }

    @Test
    fun aFolderNameOrFileNameMatches() {
        assertEquals(listOf("c"), search("screenshots"))
        assertEquals(listOf("a", "b"), search("camera"))
        assertEquals(listOf("a"), search("img_1"))
    }

    @Test
    fun anythingThatMatchesNothingGivesAnEmptyList() {
        assertEquals(emptyList<String>(), search("zebra"))
    }

    @Test
    fun favoritesOnlyKeepsJustTheHeartedPictures() {
        val hearted = setOf(decemberSnow.key.favoriteKey())
        assertEquals(listOf("c"), search("", favoritesOnly = true, favorites = hearted))
        assertEquals(emptyList<String>(), search("", favoritesOnly = true))
    }

    @Test
    fun favoritesOnlyAndSearchWorkTogether() {
        val hearted = setOf(juneBeach.key.favoriteKey(), decemberSnow.key.favoriteKey())
        assertEquals(listOf("a"), search("2024", favoritesOnly = true, favorites = hearted))
    }
}
