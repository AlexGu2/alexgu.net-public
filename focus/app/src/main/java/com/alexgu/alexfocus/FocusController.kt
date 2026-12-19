package com.alexgu.alexfocus

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Starts and ends Focus mode. Everything that changes what is running goes through here, so it happens once. */
object FocusController {
    /** Starts a timer of this many minutes and the service that covers other apps. */
    @Synchronized
    fun start(context: Context, minutes: Int, blocking: Blocking, now: Long = System.currentTimeMillis()) {
        context.focusApp.active.set(ActiveFocus(now, FocusTimer.minutesAllowed(minutes) * 60, blocking))
        startService(context)
    }

    /** Starts Focus mode with no timer: other apps stay covered until Alex ends it. */
    @Synchronized
    fun startOpenEnded(context: Context, blocking: Blocking, now: Long = System.currentTimeMillis()) {
        context.focusApp.active.set(ActiveFocus(now, 0, blocking))
        startService(context)
    }

    /** Starts a Pomodoro: round 1 of focus now, then breaks and rounds on their own. */
    @Synchronized
    fun startPomodoro(context: Context, blocking: Blocking, now: Long = System.currentTimeMillis()) {
        context.focusApp.active.set(Pomodoro.firstRound(now, blocking))
        startService(context)
    }

    /**
     * Moves a Pomodoro on when its round or break runs out: a finished focus round is saved like any finished timer,
     * then the break (or the next round) starts. Returns what runs now, or null when the Pomodoro is over.
     */
    @Synchronized
    fun advancePomodoro(context: Context, now: Long = System.currentTimeMillis()): ActiveFocus? {
        val app = context.focusApp
        val active = app.active.get() ?: return null
        if (!active.isPomodoro || !FocusTimer.isFinished(active, now)) return active
        if (!active.onBreak) saveSession(context, active, now)
        val next = Pomodoro.next(active, now)
        if (next == null) {
            app.active.clear()
            context.stopService(Intent(context, FocusService::class.java))
        } else {
            app.active.set(next)
        }
        return next
    }

    /** Makes sure the covering service is running when a timer is on (after the phone restarted, say). */
    fun resumeIfRunning(context: Context) {
        if (context.focusApp.active.get() != null) startService(context)
    }

    /**
     * Ends Focus mode now, finished or left early: saves the session, stops covering apps and queues it for the
     * server. Returns the session, or null when nothing was saved: no timer was running (someone else already ended
     * it), strict mode has no unlocks left to end a running timer early, or a Pomodoro was ended on its break.
     */
    @Synchronized
    fun end(context: Context, now: Long = System.currentTimeMillis()): FocusSession? {
        val app = context.focusApp
        val active = app.active.get() ?: return null
        val rules = app.rules
        if (!FocusRules.mayEnd(rules.strict, active, now, rules.unlocksLeft)) return null
        if (FocusRules.usesUnlock(rules.strict, active, now)) rules.unlocksLeft -= 1
        // A break has no focus in it, so ending a Pomodoro on its break saves nothing.
        val session = if (active.onBreak) null else saveSession(context, active, now)
        app.active.clear()
        context.stopService(Intent(context, FocusService::class.java))
        return session
    }

    private fun saveSession(context: Context, active: ActiveFocus, now: Long): FocusSession {
        val app = context.focusApp
        app.rules.streak = FocusRules.streakAfter(app.rules.streak, active, now)
        val session = FocusTimer.sessionFor(active, now)
        app.sessions.add(session)
        SyncWorker.enqueue(context)
        return session
    }

    private fun startService(context: Context) {
        ContextCompat.startForegroundService(context, Intent(context, FocusService::class.java))
    }
}
