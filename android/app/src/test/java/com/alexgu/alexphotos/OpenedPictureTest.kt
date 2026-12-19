package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenedPictureTest {
    private val hidden = FileKey("secret.jpg", 100, 5)
    private val locked = LockedPictures().lock(listOf(hidden.favoriteKey()))

    @Test
    fun aPictureHiddenInLockedIsNotShownWhenAnotherAppOpensIt() {
        assertEquals(OpenedPictureDecision.HIDDEN_IN_LOCKED, decideOpenedPicture(hidden, locked))
    }

    @Test
    fun aPictureThatIsNotLockedIsShown() {
        assertEquals(OpenedPictureDecision.SHOW, decideOpenedPicture(FileKey("beach.jpg", 200, 6), locked))
    }

    @Test
    fun aPictureFromOutsideThePhonesLibraryIsShownBecauseItCannotBeLocked() {
        assertEquals(OpenedPictureDecision.SHOW, decideOpenedPicture(null, locked))
    }

    @Test
    fun aPictureWithTheSameNameButAnotherSizeOrDateIsNotMistakenForALockedOne() {
        assertEquals(OpenedPictureDecision.SHOW, decideOpenedPicture(FileKey("secret.jpg", 101, 5), locked))
        assertEquals(OpenedPictureDecision.SHOW, decideOpenedPicture(FileKey("secret.jpg", 100, 6), locked))
    }

    @Test
    fun onlyPicturesAreOpenedNotVideosOrOtherFiles() {
        assertEquals(true, canOpenInViewer("image/jpeg"))
        assertEquals(true, canOpenInViewer("image/png"))
        assertEquals(false, canOpenInViewer("video/mp4"))
        assertEquals(false, canOpenInViewer(null))
    }
}
