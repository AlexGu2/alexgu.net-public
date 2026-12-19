package com.alexgu.alexfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusRulesTest {
    private val start = 1_000_000L
    private val timer = ActiveFocus(start, 60)
    private val open = ActiveFocus(start, 0)
    private val during = start + 30_000
    private val after = start + 60_000

    @Test
    fun onlyEndingARunningTimerInStrictModeUsesAnUnlock() {
        assertTrue(FocusRules.usesUnlock(true, timer, during))
        assertFalse(FocusRules.usesUnlock(false, timer, during))
        assertFalse(FocusRules.usesUnlock(true, timer, after))
        assertFalse(FocusRules.usesUnlock(true, open, during))
    }

    @Test
    fun withNoUnlocksLeftAStrictTimerCannotBeEndedEarlyButEverythingElseCanEnd() {
        assertFalse(FocusRules.mayEnd(true, timer, during, 0))
        assertTrue(FocusRules.mayEnd(true, timer, during, 1))
        assertTrue(FocusRules.mayEnd(true, timer, after, 0))
        assertTrue(FocusRules.mayEnd(true, open, during, 0))
        assertTrue(FocusRules.mayEnd(false, timer, during, 0))
    }

    @Test
    fun theStreakGrowsWithFinishedTimersAndResetsWhenOneIsEndedEarly() {
        assertEquals(4, FocusRules.streakAfter(3, timer, after))
        assertEquals(0, FocusRules.streakAfter(3, timer, during))
        assertEquals(3, FocusRules.streakAfter(3, open, during))
    }

    @Test
    fun strictModeClosesTheShadeAndLeavesSettingsAndUninstallScreens() {
        assertEquals(StrictMode.Reaction.CLOSE_SHADE, StrictMode.reactionTo("com.android.systemui", false))
        assertEquals(StrictMode.Reaction.GO_HOME, StrictMode.reactionTo("com.android.settings", false))
        assertEquals(StrictMode.Reaction.GO_HOME, StrictMode.reactionTo("com.google.android.packageinstaller", false))
        assertEquals(StrictMode.Reaction.NOTHING, StrictMode.reactionTo("com.samsung.android.dialer", false))
    }

    @Test
    fun strictModeLeavesALockedPhoneAlone() {
        assertEquals(StrictMode.Reaction.NOTHING, StrictMode.reactionTo("com.android.systemui", true))
        assertEquals(StrictMode.Reaction.NOTHING, StrictMode.reactionTo("com.android.settings", true))
    }
}
