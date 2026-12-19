package com.alexgu.alexfocus

/** One finished stretch of Focus mode. The id is made on the phone so the server saves a resent session once. */
data class FocusSession(
    val id: String,
    val startedAt: Long,
    /** How long Focus mode really lasted. */
    val seconds: Int,
    /** How long the timer was set for. */
    val plannedSeconds: Int,
    /** True once the server has it. */
    val uploaded: Boolean = false,
)

/** What Focus mode covers: every app but the allowed ones, or only social media apps (No socials mode). */
enum class Blocking { EVERYTHING, SOCIALS }

/**
 * Focus mode as it is running now. Only the start, the planned length and what it covers are kept: the rest is worked
 * out from the clock. A planned length of 0 means there is no timer: Focus mode lasts until Alex ends it.
 */
data class ActiveFocus(
    val startedAt: Long,
    val plannedSeconds: Int,
    val blocking: Blocking = Blocking.EVERYTHING,
    /** Which Pomodoro round this is, 1 to 4; 0 when this is not a Pomodoro. */
    val pomodoroRound: Int = 0,
    /** True during a Pomodoro break, when nothing is covered. */
    val onBreak: Boolean = false,
) {
    val isOpenEnded: Boolean get() = plannedSeconds == 0
    val isPomodoro: Boolean get() = pomodoroRound > 0
}
