package com.alexgu.alexfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusTimerTest {
    private val start = 1_000_000L
    private val twentyFiveMinutes = ActiveFocus(start, 25 * 60)

    @Test
    fun theTimerCountsDownFromTheLengthChosen() {
        assertEquals(1500, FocusTimer.remainingSeconds(twentyFiveMinutes, start))
        assertEquals(1500 - 90, FocusTimer.remainingSeconds(twentyFiveMinutes, start + 90_000))
        assertEquals(90, FocusTimer.elapsedSeconds(twentyFiveMinutes, start + 90_999))
    }

    @Test
    fun itNeverGoesBelowZeroOrBeforeTheStart() {
        assertEquals(0, FocusTimer.remainingSeconds(twentyFiveMinutes, start + 99 * 60_000))
        assertEquals(1500, FocusTimer.remainingSeconds(twentyFiveMinutes, start - 5_000))
        assertEquals(1500, FocusTimer.elapsedSeconds(twentyFiveMinutes, start + 99 * 60_000))
    }

    @Test
    fun itIsFinishedExactlyWhenTheTimeIsUp() {
        assertFalse(FocusTimer.isFinished(twentyFiveMinutes, start + 1_499_000))
        assertTrue(FocusTimer.isFinished(twentyFiveMinutes, start + 1_500_000))
    }

    @Test
    fun leaveMakesYouWaitTenSecondsFromWhenYouAsked() {
        val asked = 5_000L
        assertEquals(10, FocusTimer.leaveSecondsLeft(asked, asked))
        assertEquals(7, FocusTimer.leaveSecondsLeft(asked, asked + 3_400))
        assertEquals(0, FocusTimer.leaveSecondsLeft(asked, asked + 10_000))
        assertEquals(0, FocusTimer.leaveSecondsLeft(asked, asked + 60_000))
    }

    @Test
    fun theClockShowsMinutesAndSecondsAndHoursWhenNeeded() {
        assertEquals("0:00", FocusTimer.clock(0))
        assertEquals("0:09", FocusTimer.clock(9))
        assertEquals("24:59", FocusTimer.clock(24 * 60 + 59))
        assertEquals("1:05:00", FocusTimer.clock(3900))
        assertEquals("0:00", FocusTimer.clock(-4))
    }

    @Test
    fun lengthsAreKeptBetweenOneMinuteAndFourHours() {
        assertEquals(1, FocusTimer.minutesAllowed(0))
        assertEquals(25, FocusTimer.minutesAllowed(25))
        assertEquals(240, FocusTimer.minutesAllowed(9999))
    }

    @Test
    fun aSessionLeftEarlyRecordsHowLongItReallyLasted() {
        val session = FocusTimer.sessionFor(twentyFiveMinutes, start + 7 * 60_000, "left-early")
        assertEquals("left-early", session.id)
        assertEquals(start, session.startedAt)
        assertEquals(420, session.seconds)
        assertEquals(1500, session.plannedSeconds)
        assertFalse(session.uploaded)
    }

    @Test
    fun aSessionEndedAtOnceStillCountsOneSecondBecauseTheServerNeedsAtLeastOne() {
        assertEquals(1, FocusTimer.sessionFor(twentyFiveMinutes, start).seconds)
    }

    @Test
    fun aFinishedSessionRecordsTheWholeTimerEvenIfTheCheckCameLate() {
        assertEquals(1500, FocusTimer.sessionFor(twentyFiveMinutes, start + 3_000_000).seconds)
    }

    @Test
    fun aSessionWithNoTimerCountsUpAndNeverEndsOnItsOwn() {
        val open = ActiveFocus(start, 0)
        assertTrue(open.isOpenEnded)
        assertFalse(twentyFiveMinutes.isOpenEnded)
        assertEquals(0, FocusTimer.shownSeconds(open, start))
        assertEquals(3 * 3600, FocusTimer.shownSeconds(open, start + 3 * 3600_000L))
        assertFalse(FocusTimer.isFinished(open, start + 25 * 3600_000L))
        assertEquals(99 * 3600, FocusTimer.elapsedSeconds(open, start + 99 * 3600_000L))
    }

    @Test
    fun aTimedSessionShowsTimeLeftWhileAnOpenOneShowsTimeSoFar() {
        assertEquals(1500 - 90, FocusTimer.shownSeconds(twentyFiveMinutes, start + 90_000))
        assertEquals(90, FocusTimer.shownSeconds(ActiveFocus(start, 0), start + 90_000))
    }

    @Test
    fun endingASessionWithNoTimerSavesTheTimeSpentAsItsLengthBecauseTheServerNeedsOne() {
        val session = FocusTimer.sessionFor(ActiveFocus(start, 0), start + 600_000, id = "open")
        assertEquals(600, session.seconds)
        assertEquals(600, session.plannedSeconds)
    }
}
