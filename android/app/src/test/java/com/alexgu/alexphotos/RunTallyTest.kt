package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RunTallyTest {
    @Test
    fun progressFromSeveralFilesAddsUpAndOnlyReportsWhenThePercentageMoves() {
        val tally = RunTally(handledBefore = 2, total = 12, bytesTotal = 1_000_000)

        val first = tally.sent("a.jpg", 500_000)
        assertNotNull(first)
        assertEquals(500_000L, first!!.bytesDone)
        assertNull(tally.sent("b.jpg", 0))
        assertEquals(750_000L, tally.sent("b.jpg", 250_000)!!.bytesDone)
    }

    @Test
    fun filesHandledCountOnTopOfThoseFromEarlierTries() {
        val tally = RunTally(handledBefore = 2, total = 12, bytesTotal = 10)
        tally.handledOne()
        tally.handledOne()
        assertEquals(4, tally.done)
    }

    @Test
    fun failuresInARowAreCountedAndAnySuccessStartsThemOver() {
        val tally = RunTally(handledBefore = 0, total = 5, bytesTotal = 10)
        assertEquals(1, tally.failed("a: broke"))
        assertEquals(2, tally.failed("b: broke"))
        tally.succeeded()
        assertEquals(1, tally.failed("c: broke"))
        assertEquals("c: broke", tally.problem)
    }
}
