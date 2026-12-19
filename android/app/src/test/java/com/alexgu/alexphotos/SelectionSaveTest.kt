package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionSaveTest {
    private var number = 0

    private fun entry(onPhone: Boolean, backedUp: Boolean) = LibraryEntry(
        id = "e${number++}",
        key = FileKey("a.jpg", 1L, 1L),
        isVideo = false,
        localId = if (onPhone) 1L else null,
        serverId = if (backedUp) 7L else null,
        serverHasPreview = backedUp,
    )

    @Test
    fun onlyPicturesThatAreOnTheServerAndNotOnThePhoneCanBeSaved() {
        val serverOnly = entry(onPhone = false, backedUp = true)
        val both = entry(onPhone = true, backedUp = true)
        val phoneOnly = entry(onPhone = true, backedUp = false)

        assertEquals(listOf(serverOnly), SelectionSave.saveable(listOf(phoneOnly, serverOnly, both)))
    }

    @Test
    fun theButtonIsGrayedOutWhenNothingChosenCanBeSaved() {
        assertFalse(SelectionSave.canSave(emptyList()))
        assertFalse(SelectionSave.canSave(listOf(entry(true, true), entry(true, false))))
        assertTrue(SelectionSave.canSave(listOf(entry(true, false), entry(false, true))))
    }

    @Test
    fun theSummaryCountsWhatWasSavedAndWhatFailed() {
        assertEquals("Saved 3 pictures to your phone's gallery.", SelectionSave.summary(saved = 3, failed = 0))
        assertEquals("Saved 1 picture to your phone's gallery.", SelectionSave.summary(saved = 1, failed = 0))
        assertEquals(
            "Saved 2, but 1 could not be saved. Try again when the server is reachable.",
            SelectionSave.summary(saved = 2, failed = 1),
        )
        assertEquals(
            "None could be saved. Try again when the server is reachable.",
            SelectionSave.summary(saved = 0, failed = 2),
        )
    }
}
