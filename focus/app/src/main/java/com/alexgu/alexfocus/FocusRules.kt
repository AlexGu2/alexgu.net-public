package com.alexgu.alexfocus

/** The rules about leaving Focus mode: when it costs an emergency unlock, and what happens to the streak. */
object FocusRules {
    /** How many times a timed session can be ended early in strict mode. They do not come back on their own. */
    const val STARTING_UNLOCKS = 5

    /** Ending now uses an unlock: only in strict mode, and only for a timer that has not run out. */
    fun usesUnlock(strict: Boolean, active: ActiveFocus, now: Long): Boolean =
        strict && !active.isOpenEnded && !active.onBreak && !FocusTimer.isFinished(active, now)

    fun mayEnd(strict: Boolean, active: ActiveFocus, now: Long, unlocksLeft: Int): Boolean =
        !usesUnlock(strict, active, now) || unlocksLeft > 0

    /**
     * Completed timers in a row. A finished timer adds one, a timer ended early starts again at zero, and a session
     * with no timer has nothing to complete, so it leaves the streak alone.
     */
    fun streakAfter(streak: Int, active: ActiveFocus, now: Long): Int =
        when {
            active.isOpenEnded || active.onBreak -> streak
            FocusTimer.isFinished(active, now) -> streak + 1
            else -> 0
        }
}
