package com.alexgu.alexfocus

import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class SessionSyncTest {
    private lateinit var folder: File
    private lateinit var store: SessionStore

    @Before
    fun setUp() {
        folder = kotlin.io.path.createTempDirectory("alex-focus-sync").toFile()
        store = SessionStore(File(folder, "sessions.json"))
        store.add(FocusSession("first", 100, 60, 60))
        store.add(FocusSession("second", 200, 60, 60))
        store.add(FocusSession("third", 300, 60, 60))
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    @Test
    fun sendsEverythingNotYetSentOldestFirst() {
        val sent = mutableListOf<String>()
        val result = SessionSync.sendPending(store) { sent += it.id }
        assertEquals(listOf("first", "second", "third"), sent)
        assertEquals(3, result.sent)
        assertNull(result.problem)
        assertEquals(0, store.pending().size)
    }

    @Test
    fun sendsNothingAgainOnceSent() {
        SessionSync.sendPending(store) { }
        val sent = mutableListOf<String>()
        SessionSync.sendPending(store) { sent += it.id }
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun stopsAtTheFirstProblemAndKeepsTheRestToTryLater() {
        val problem = IOException("offline")
        var calls = 0
        val result = SessionSync.sendPending(store) {
            calls += 1
            if (calls == 2) throw problem
        }
        assertEquals(1, result.sent)
        assertSame(problem, result.problem)
        assertEquals(listOf("second", "third"), store.pending().map { it.id })
    }
}
