package com.alexgu.alexfocus

/**
 * Pomodoro mode: 4 rounds of 25 minutes of focus, each followed by a 5-minute break, with a 15-minute break after
 * the last. Other apps are covered during focus rounds and open during breaks. Only focus rounds are saved.
 */
object Pomodoro {
    const val ROUNDS = 4
    const val FOCUS_MINUTES = 25
    const val SHORT_BREAK_MINUTES = 5
    const val LONG_BREAK_MINUTES = 15

    fun firstRound(now: Long, blocking: Blocking): ActiveFocus =
        ActiveFocus(now, FOCUS_MINUTES * 60, blocking, pomodoroRound = 1)

    /** What follows a finished focus round or break, starting now; null once the long break is over. */
    fun next(finished: ActiveFocus, now: Long): ActiveFocus? {
        val round = finished.pomodoroRound
        return when {
            !finished.onBreak -> {
                val minutes = if (round >= ROUNDS) LONG_BREAK_MINUTES else SHORT_BREAK_MINUTES
                finished.copy(startedAt = now, plannedSeconds = minutes * 60, onBreak = true)
            }
            round >= ROUNDS -> null
            else -> finished.copy(startedAt = now, plannedSeconds = FOCUS_MINUTES * 60, pomodoroRound = round + 1, onBreak = false)
        }
    }

    /** "Focus 1 of 4", "Break", "Long break": the heading while a Pomodoro runs. */
    fun title(active: ActiveFocus): String =
        when {
            !active.onBreak -> "Focus ${active.pomodoroRound} of $ROUNDS"
            active.pomodoroRound >= ROUNDS -> "Long break"
            else -> "Break"
        }
}
