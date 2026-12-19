package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomAlbumsTest {
    private fun entry(name: String, takenAt: Long) =
        LibraryEntry("id-$name", FileKey(name, 1L, takenAt), false, 1L, null, false)

    private val a = entry("a.jpg", 300)
    private val b = entry("b.jpg", 200)
    private val c = entry("c.jpg", 100)
    private val library = listOf(a, b, c)

    private fun keys(vararg entries: LibraryEntry) = entries.map { it.key.favoriteKey() }

    @Test
    fun addingToANewNameMakesTheAlbum() {
        val albums = CustomAlbums().add("Trip", keys(a, b))

        val shown = albums.asAlbums(library)

        assertEquals(listOf("Trip"), shown.map { it.name })
        assertEquals(listOf(a, b), shown.single().entries)
        assertTrue(CustomAlbums.isCustom(shown.single()))
    }

    @Test
    fun addingAgainKeepsWhatWasThereAndNeverDuplicates() {
        val albums = CustomAlbums().add("Trip", keys(a)).add("Trip", keys(a, c))

        assertEquals(listOf(a, c), albums.asAlbums(library).single().entries)
    }

    @Test
    fun picturesAreShownNewestFirstWhateverTheOrderTheyWereAdded() {
        val albums = CustomAlbums().add("Trip", keys(c, a, b))

        assertEquals(listOf(a, b, c), albums.asAlbums(library).single().entries)
    }

    @Test
    fun aBlankNameChangesNothing() {
        assertEquals(CustomAlbums(), CustomAlbums().add("   ", keys(a)))
    }

    @Test
    fun namesAreTrimmedAndMatchedWithoutCaseTricks() {
        val albums = CustomAlbums().add("  Trip  ", keys(a))
        assertEquals(setOf("Trip"), albums.albums.keys)
    }

    @Test
    fun removingPicturesTakesThemOutAndAnEmptyAlbumDisappears() {
        val albums = CustomAlbums().add("Trip", keys(a, b)).remove("Trip", keys(a))
        assertEquals(listOf(b), albums.asAlbums(library).single().entries)

        assertEquals(emptyList<Album>(), albums.remove("Trip", keys(b)).asAlbums(library))
    }

    @Test
    fun deletingAnAlbumLeavesTheOthersAlone() {
        val albums = CustomAlbums().add("Trip", keys(a)).add("Home", keys(b)).delete("Trip")
        assertEquals(listOf("Home"), albums.asAlbums(library).map { it.name })
    }

    @Test
    fun anAlbumWhosePicturesAreGoneIsLeftOutButComesBackIfTheyReturn() {
        val albums = CustomAlbums().add("Trip", keys(a))
        assertEquals(emptyList<Album>(), albums.asAlbums(listOf(b, c)))
        assertEquals(1, albums.asAlbums(library).size)
    }

    @Test
    fun albumsAreOrderedByTheirNewestPicture() {
        val albums = CustomAlbums().add("Old", keys(c)).add("New", keys(a))
        assertEquals(listOf("New", "Old"), albums.asAlbums(library).map { it.name })
    }

    @Test
    fun phoneFoldersAreNeverCalledCustom() {
        assertFalse(CustomAlbums.isCustom(Album("DCIM/Camera/", "Camera", listOf(a))))
        assertFalse(CustomAlbums.isCustom(Album(null, "Other", listOf(a))))
    }

    @Test
    fun albumsSurviveBeingSavedAndReadBackEvenWithOddCharacters() {
        val albums = CustomAlbums().add("Mom's \"best\" 🎉", keys(a, b)).add("Home", keys(c))

        assertEquals(albums, CustomAlbums.decode(albums.encode()))
    }

    @Test
    fun nothingSavedOrAnUnreadableSaveMeansNoAlbums() {
        assertEquals(CustomAlbums(), CustomAlbums.decode(null))
        assertEquals(CustomAlbums(), CustomAlbums.decode(""))
    }

    @Test
    fun controlCharactersAreRemovedFromNames() {
        assertEquals("ab", CustomAlbums.cleanName("a\u001Fb\n"))
        assertEquals("", CustomAlbums.cleanName("  \t "))
    }
}
