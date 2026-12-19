package com.alexgu.alexfocus

import java.util.UUID

/** The arithmetic of the Focus timer. Times are milliseconds since 1970, as from System.currentTimeMillis(). */
object FocusTimer {
    /** How long Leave must wait before it can be pressed, so leaving is never an impulse. */
    const val LEAVE_WAIT_SECONDS = 10
    const val MIN_MINUTES = 1
    const val MAX_MINUTES = 240

    fun elapsedSeconds(active: ActiveFocus, now: Long): Int {
        val longest = if (active.isOpenEnded) Int.MAX_VALUE else active.plannedSeconds
        return ((now - active.startedAt) / 1000).coerceIn(0, longest.toLong()).toInt()
    }

    /** Seconds left on a timer. An open-ended session has no end, so this is only for timed ones. */
    fun remainingSeconds(active: ActiveFocus, now: Long): Int = active.plannedSeconds - elapsedSeconds(active, now)

    fun isFinished(active: ActiveFocus, now: Long): Boolean =
        !active.isOpenEnded && remainingSeconds(active, now) == 0

    /** The number to show big: time left on a timer, or time so far when there is no timer. */
    fun shownSeconds(active: ActiveFocus, now: Long): Int =
        if (active.isOpenEnded) elapsedSeconds(active, now) else remainingSeconds(active, now)

    /** Seconds still to wait before Leave works, counted from when the leave question was opened. */
    fun leaveSecondsLeft(askedAt: Long, now: Long): Int =
        (LEAVE_WAIT_SECONDS - ((now - askedAt) / 1000).toInt()).coerceIn(0, LEAVE_WAIT_SECONDS)

    /** "24:59", or "1:05:00" from an hour up. */
    fun clock(totalSeconds: Int): String {
        val seconds = totalSeconds.coerceAtLeast(0)
        val hours = seconds / 3600
        val minutes = seconds % 3600 / 60
        val rest = seconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, rest) else "%d:%02d".format(minutes, rest)
    }

    fun minutesAllowed(minutes: Int): Int = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)

    /** The session to save when Focus mode ends now, finished or left early. At least one second, as the server needs. */
    fun sessionFor(active: ActiveFocus, now: Long, id: String = UUID.randomUUID().toString()): FocusSession {
        val seconds = elapsedSeconds(active, now).coerceAtLeast(1)
        // With no timer nothing was planned, and the server needs a length of at least a second: it gets the time spent.
        return FocusSession(
            id = id,
            startedAt = active.startedAt,
            seconds = seconds,
            plannedSeconds = if (active.isOpenEnded) seconds else active.plannedSeconds,
        )
    }
}
