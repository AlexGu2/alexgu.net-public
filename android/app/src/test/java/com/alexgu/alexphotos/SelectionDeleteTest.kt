package com.alexgu.alexphotos

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionDeleteTest {
    private fun entry(onPhone: Boolean, backedUp: Boolean) = LibraryEntry(
        id = "e${nextNumber++}",
        key = FileKey("a.jpg", 1L, 1L),
        isVideo = false,
        localId = if (onPhone) 1L else null,
        serverId = if (backedUp) 7L else null,
        serverHasPreview = backedUp,
        folder = "Camera",
    )

    private var nextNumber = 0

    private val onlyOnPhone get() = entry(onPhone = true, backedUp = false)
    private val onBoth get() = entry(onPhone = true, backedUp = true)
    private val onlyOnServer get() = entry(onPhone = false, backedUp = true)

    @Test
    fun deleteOnServerIsGrayedOutWhenNothingChosenIsBackedUp() {
        assertFalse(SelectionDelete.canDeleteOnServer(listOf(onlyOnPhone)))
        assertFalse(SelectionDelete.canDeleteOnServer(emptyList()))
    }

    @Test
    fun deleteOnServerWorksWhenAtLeastOneChosenPictureIsBackedUp() {
        assertTrue(SelectionDelete.canDeleteOnServer(listOf(onBoth)))
        assertTrue(SelectionDelete.canDeleteOnServer(listOf(onlyOnPhone, onlyOnServer)))
    }

    @Test
    fun deleteLocallyNeedsAPictureThatIsOnThePhone() {
        assertTrue(SelectionDelete.canDeleteLocally(listOf(onlyOnPhone)))
        assertTrue(SelectionDelete.canDeleteLocally(listOf(onBoth, onlyOnServer)))
        assertFalse(SelectionDelete.canDeleteLocally(listOf(onlyOnServer)))
        assertFalse(SelectionDelete.canDeleteLocally(emptyList()))
    }

    @Test
    fun deletingLocallyAsksFirstOnlyWhenAChosenPhonePictureIsNotBackedUp() {
        assertTrue(SelectionDelete.needsLocalConfirmation(listOf(onlyOnPhone)))
        assertTrue(SelectionDelete.needsLocalConfirmation(listOf(onBoth, onlyOnPhone)))
        assertFalse(SelectionDelete.needsLocalConfirmation(listOf(onBoth)))
        assertFalse(SelectionDelete.needsLocalConfirmation(listOf(onBoth, onlyOnServer)))
    }
}
