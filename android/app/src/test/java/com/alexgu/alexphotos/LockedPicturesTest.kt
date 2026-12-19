package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockedPicturesTest {
    private fun entry(name: String, takenAt: Long) =
        LibraryEntry("id-$name", FileKey(name, 1L, takenAt), false, 1L, null, false)

    private val a = entry("a.jpg", 300)
    private val b = entry("b.jpg", 200)
    private val c = entry("c.jpg", 100)
    private val library = listOf(a, b, c)

    private fun keys(vararg entries: LibraryEntry) = entries.map { it.key.favoriteKey() }

    @Test
    fun lockedPicturesLeaveTheLibraryAndGoToTheLockedAlbum() {
        val locked = LockedPictures().lock(keys(b))

        assertEquals(listOf(a, c), locked.visible(library))
        assertEquals(listOf(b), locked.hidden(library))
    }

    @Test
    fun hiddenPicturesAreNewestFirst() {
        val locked = LockedPictures().lock(keys(c, a))

        assertEquals(listOf(a, c), locked.hidden(library))
    }

    @Test
    fun unlockingBringsThemBack() {
        val locked = LockedPictures().lock(keys(a, b)).unlock(keys(a))

        assertEquals(listOf(a, c), locked.visible(library))
        assertEquals(listOf(b), locked.hidden(library))
    }

    @Test
    fun nothingLockedMeansNoLockedAlbumAndNothingHidden() {
        val none = LockedPictures()

        assertNull(none.album(library))
        assertEquals(library, none.visible(library))
    }

    @Test
    fun theLockedAlbumHasItsOwnMarkerAndName() {
        val album = LockedPictures().lock(keys(a)).album(library)!!

        assertEquals("Locked", album.name)
        assertEquals(listOf(a), album.entries)
        assertTrue(LockedPictures.isLockedAlbum(album))
        assertFalse(LockedPictures.isLockedAlbum(Album("DCIM/Camera/", "Camera", listOf(a))))
        assertFalse(LockedPictures.isLockedAlbum(Album(null, "Other", listOf(a))))
    }

    @Test
    fun aLockedPictureThatIsNoLongerAnywhereLeavesNoEmptyAlbum() {
        val locked = LockedPictures().lock(keys(a))

        assertNull(locked.album(listOf(b, c)))
    }

    @Test
    fun theLockedListSurvivesBeingSavedAndReadBack() {
        val locked = LockedPictures().lock(keys(a, b))

        assertEquals(locked, LockedPictures.decode(locked.encode()))
        assertEquals(LockedPictures(), LockedPictures.decode(null))
        assertEquals(LockedPictures(), LockedPictures.decode(""))
    }
}
