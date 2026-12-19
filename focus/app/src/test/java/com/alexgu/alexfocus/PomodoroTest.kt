package com.alexgu.alexfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PomodoroTest {
    private fun runThrough(): List<ActiveFocus> {
        val steps = mutableListOf(Pomodoro.firstRound(0, Blocking.SOCIALS))
        while (true) steps += Pomodoro.next(steps.last(), steps.size * 1000L) ?: break
        return steps
    }

    @Test
    fun fourRoundsWithShortBreaksAndALongOneAtTheEnd() {
        val steps = runThrough()
        assertEquals(
            listOf("Focus 1 of 4", "Break", "Focus 2 of 4", "Break", "Focus 3 of 4", "Break", "Focus 4 of 4", "Long break"),
            steps.map { Pomodoro.title(it) },
        )
        assertEquals(listOf(25, 5, 25, 5, 25, 5, 25, 15), steps.map { it.plannedSeconds / 60 })
        assertTrue(steps.all { it.blocking == Blocking.SOCIALS })
        assertNull(Pomodoro.next(steps.last(), 0))
    }

    @Test
    fun aBreakNeverCostsAnUnlockOrTheStreak() {
        val onBreak = runThrough()[1]
        assertFalse(FocusRules.usesUnlock(strict = true, onBreak, now = 2000))
        assertEquals(3, FocusRules.streakAfter(3, onBreak, now = 2000))
    }

    @Test
    fun aFinishedFocusRoundCountsTowardTheStreak() {
        val round = Pomodoro.firstRound(0, Blocking.EVERYTHING)
        assertEquals(4, FocusRules.streakAfter(3, round, now = 25 * 60_000L))
    }
}
