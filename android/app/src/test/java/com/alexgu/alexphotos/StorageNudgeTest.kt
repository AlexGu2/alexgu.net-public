package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageNudgeTest {
    private val gb = 1_000_000_000L
    private val day = StorageNudge.QUIET_AFTER_DISMISSING_MILLISECONDS
    private val now = 10 * day

    @Test
    fun underTenPercentFreeIsLow() {
        assertTrue(StorageNudge.isLow(freeBytes = 9 * gb, totalBytes = 100 * gb))
        assertFalse(StorageNudge.isLow(freeBytes = 10 * gb, totalBytes = 100 * gb))
    }

    @Test
    fun underTwoGigabytesFreeIsLowEvenOnASmallPercentage() {
        assertTrue(StorageNudge.isLow(freeBytes = 1 * gb, totalBytes = 8 * gb))
        assertFalse(StorageNudge.isLow(freeBytes = 3 * gb, totalBytes = 8 * gb))
    }

    @Test
    fun anUnknownSizeIsNeverLow() {
        assertFalse(StorageNudge.isLow(freeBytes = 0, totalBytes = 0))
    }

    @Test
    fun theCardShowsWhenLowAndSomethingBackedUpCouldGo() {
        assertTrue(StorageNudge.shouldShow(5 * gb, 100 * gb, backedUpBytesOnPhone = 3 * gb, dismissedAt = 0, now = now))
    }

    @Test
    fun nothingBackedUpOnThePhoneMeansNothingToOffer() {
        assertFalse(StorageNudge.shouldShow(5 * gb, 100 * gb, backedUpBytesOnPhone = 0, dismissedAt = 0, now = now))
    }

    @Test
    fun plentyOfRoomMeansNoCard() {
        assertFalse(StorageNudge.shouldShow(50 * gb, 100 * gb, backedUpBytesOnPhone = 3 * gb, dismissedAt = 0, now = now))
    }

    @Test
    fun notNowHidesTheCardForADayAndThenItComesBack() {
        val dismissed = now - day / 2
        assertFalse(StorageNudge.shouldShow(5 * gb, 100 * gb, 3 * gb, dismissedAt = dismissed, now = now))
        assertTrue(StorageNudge.shouldShow(5 * gb, 100 * gb, 3 * gb, dismissedAt = now - day - 1, now = now))
    }

    @Test
    fun theMessageSaysHowMuchIsFreeAndHowMuchCouldBeFreed() {
        assertEquals(
            "Your phone is almost full (1.50 GB free). 3.00 GB of what is on it is backed up and could be removed.",
            StorageNudge.message(freeBytes = 1_500_000_000L, backedUpBytesOnPhone = 3 * gb),
        )
    }
}
