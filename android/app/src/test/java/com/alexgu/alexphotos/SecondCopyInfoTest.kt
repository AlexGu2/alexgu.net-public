package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class SecondCopyInfoTest {
    private val zone = ZoneOffset.UTC
    private val finished = Instant.parse("2026-11-05T23:50:00Z").toEpochMilli()

    private fun info(
        finishedAt: Long? = finished,
        running: Boolean = false,
        copied: Int = 0,
        alreadyThere: Int = 0,
        problems: Int = 0,
        firstProblem: String? = null,
    ) = SecondCopyInfo(true, running, finishedAt, copied, alreadyThere, problems, firstProblem)

    @Test
    fun noSecondCopyTellsHowToSetOneUp() {
        val text = describeSecondCopy(SecondCopyInfo.NOT_SET_UP, zone)
        assertTrue(text, text.startsWith("Not set up"))
        assertTrue(text, "ALEX_PHOTOS_COPY_TO" in text)
    }

    @Test
    fun beforeTheFirstRunItSaysItIsComing() {
        assertEquals("Waiting for its first run.", describeSecondCopy(info(finishedAt = null), zone))
        assertEquals("Copying now…", describeSecondCopy(info(finishedAt = null, running = true), zone))
    }

    @Test
    fun aCleanRunSaysEverythingIsThereAndWhen() {
        assertEquals(
            "All 12 pictures are in the second copy (checked 2026-11-05 23:50).",
            describeSecondCopy(info(copied = 2, alreadyThere = 10), zone),
        )
    }

    @Test
    fun oneCopiedPictureIsNotPlural() {
        assertEquals(
            "All 1 picture is in the second copy (checked 2026-11-05 23:50).",
            describeSecondCopy(info(copied = 1), zone),
        )
    }

    @Test
    fun problemsAreCountedAndTheFirstIsShown() {
        assertEquals(
            "2026-11-05 23:50: 2 problems. 2026/10/a.jpg is missing.",
            describeSecondCopy(info(copied = 5, problems = 2, firstProblem = "2026/10/a.jpg is missing."), zone),
        )
    }

    @Test
    fun aRunInProgressIsMentionedAlongsideTheLastResult() {
        val text = describeSecondCopy(info(copied = 3, running = true), zone)
        assertTrue(text, text.endsWith(" Copying again now…"))
    }
}
