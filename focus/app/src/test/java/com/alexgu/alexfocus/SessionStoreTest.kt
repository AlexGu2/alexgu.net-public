package com.alexgu.alexfocus

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SessionStoreTest {
    private lateinit var folder: File
    private lateinit var file: File
    private val zone = ZoneId.of("America/Chicago")

    @Before
    fun setUp() {
        folder = kotlin.io.path.createTempDirectory("alex-focus-store").toFile()
        file = File(folder, "sessions.json")
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun at(month: Int, day: Int, hour: Int): Long =
        ZonedDateTime.of(2026, month, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun session(id: String, startedAt: Long, seconds: Int = 600) = FocusSession(id, startedAt, seconds, 1500)

    @Test
    fun startsEmptyWhenThereIsNoFile() {
        assertTrue(SessionStore(file).all().isEmpty())
    }

    @Test
    fun keepsSessionsAfterTheAppRestarts() {
        SessionStore(file).add(session("a", at(11, 16, 9)))
        val again = SessionStore(file).all()
        assertEquals(listOf("a"), again.map { it.id })
        assertEquals(600, again[0].seconds)
    }

    @Test
    fun savingTheSameSessionTwiceKeepsOne() {
        val store = SessionStore(file)
        store.add(session("a", at(11, 16, 9)))
        store.add(session("a", at(11, 16, 9), seconds = 999))
        assertEquals(1, store.all().size)
        assertEquals(600, store.all()[0].seconds)
    }

    @Test
    fun remembersWhichSessionsTheServerHas() {
        val store = SessionStore(file)
        store.add(session("a", at(11, 16, 9)))
        store.add(session("b", at(11, 16, 10)))
        store.markUploaded(setOf("a"))
        assertEquals(listOf("b"), store.pending().map { it.id })
        assertEquals(listOf("a", "b"), SessionStore(file).all().map { it.id })
    }

    @Test
    fun addsUpOneCalendarDayOnly() {
        val store = SessionStore(file)
        store.add(session("late-last-night", at(11, 15, 23), 1000))
        store.add(session("morning", at(11, 16, 9), 600))
        store.add(session("afternoon", at(11, 16, 15), 300))
        assertEquals(900, store.secondsOn(LocalDate.of(2026, 11, 16), zone))
        assertEquals(1000, store.secondsOn(LocalDate.of(2026, 11, 15), zone))
        assertEquals(0, store.secondsOn(LocalDate.of(2026, 11, 14), zone))
    }

    @Test
    fun aDamagedFileDoesNotCrashTheApp() {
        file.writeText("{ this is not json")
        val store = SessionStore(file)
        assertTrue(store.all().isEmpty())
        store.add(session("fresh", at(11, 16, 9)))
        assertEquals(listOf("fresh"), store.all().map { it.id })
    }
}
