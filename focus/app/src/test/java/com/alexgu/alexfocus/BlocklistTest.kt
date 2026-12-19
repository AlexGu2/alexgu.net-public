package com.alexgu.alexfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocklistTest {
    private val allowed = Blocklist.ALWAYS_ALLOWED + setOf("com.alexgu.alexfocus", "com.sec.android.app.clockpackage")

    @Test
    fun anOrdinaryAppIsCovered() {
        assertTrue(Blocklist.shouldCover("com.instagram.android", allowed))
        assertTrue(Blocklist.shouldCover("com.android.settings", allowed))
        assertTrue(Blocklist.shouldCover("com.sec.android.app.launcher", allowed))
    }

    @Test
    fun theFocusAppChosenAppsAndPhoneCallsAreNotCovered() {
        assertFalse(Blocklist.shouldCover("com.alexgu.alexfocus", allowed))
        assertFalse(Blocklist.shouldCover("com.sec.android.app.clockpackage", allowed))
        assertFalse(Blocklist.shouldCover("com.android.systemui", allowed))
        assertFalse(Blocklist.shouldCover("com.samsung.android.incallui", allowed))
        assertFalse(Blocklist.shouldCover("com.android.emergency", allowed))
    }

    @Test
    fun noSocialsCoversSocialAppsOnly() {
        for (social in listOf("com.zhiliaoapp.musically", "com.instagram.android", "com.substack.app")) {
            assertTrue(social, Blocklist.shouldCover(social, allowed, Blocking.SOCIALS))
        }
        assertFalse(Blocklist.shouldCover("com.android.chrome", allowed, Blocking.SOCIALS))
        assertFalse(Blocklist.shouldCover("com.sec.android.app.launcher", allowed, Blocking.SOCIALS))
        assertFalse(Blocklist.shouldCover("com.samsung.android.dialer", allowed, Blocking.SOCIALS))
    }

    @Test
    fun noSocialsStillCoversASocialAppChosenForFullFocus() {
        assertTrue(Blocklist.shouldCover("com.instagram.android", allowed + "com.instagram.android", Blocking.SOCIALS))
    }

    @Test
    fun nothingIsCoveredBeforeAnyAppIsKnown() {
        assertFalse(Blocklist.shouldCover(null, allowed, Blocking.SOCIALS))
        assertFalse(Blocklist.shouldCover(null, allowed))
    }

    @Test
    fun theTrackerFollowsTheAppThatCameToTheFront() {
        val tracker = ForegroundTracker()
        assertNull(tracker.current)
        tracker.update(listOf(true to "com.a", false to "com.a", true to "com.b"))
        assertEquals("com.b", tracker.current)
    }

    @Test
    fun anAppGoingToTheBackgroundDoesNotChangeWhatIsInFront() {
        val tracker = ForegroundTracker("com.b")
        tracker.update(listOf(false to "com.a"))
        assertEquals("com.b", tracker.current)
        tracker.update(emptyList())
        assertEquals("com.b", tracker.current)
    }
}
