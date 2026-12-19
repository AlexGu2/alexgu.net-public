package com.alexgu.alexfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardJsonTest {
    @Test
    fun readsAnEmptyDashboard() {
        val dashboard = DashboardJson.parse(
            """{"focus":[],"jobs":[],"zetamac":[],"chess":{"username":null,"latest":null,"history":[]}}""",
        )
        assertTrue(dashboard.focus.isEmpty())
        assertNull(dashboard.chess.username)
        assertTrue(dashboard.chess.ratings.isEmpty())
    }

    @Test
    fun readsEverythingTheServerSends() {
        val dashboard = DashboardJson.parse(
            """
            {"focus":[{"id":"x","startedAt":100,"seconds":60,"plannedSeconds":120}],
             "jobs":[{"id":3,"company":"Acme","role":"Intern","appliedAt":200}],
             "zetamac":[{"id":4,"score":47,"playedAt":300}],
             "chess":{"username":"some_player",
               "latest":{"fetchedAt":5,"ratings":{"rapid":{"rating":712,"best":745},"blitz":{"rating":655,"best":null}}},
               "history":[{"day":"2026-11-16","mode":"rapid","rating":712}]}}
            """,
        )
        assertEquals(FocusSession("x", 100, 60, 120, uploaded = true), dashboard.focus[0])
        assertEquals(Job(3, "Acme", "Intern", 200), dashboard.jobs[0])
        assertEquals(ZetamacScore(4, 47, 300), dashboard.zetamac[0])
        assertEquals("some_player", dashboard.chess.username)
        assertEquals(ChessMode(712, 745), dashboard.chess.ratings["rapid"])
        assertEquals(ChessMode(655, null), dashboard.chess.ratings["blitz"])
        assertEquals(ChessSnapshot("2026-11-16", "rapid", 712), dashboard.chess.history[0])
    }
}
