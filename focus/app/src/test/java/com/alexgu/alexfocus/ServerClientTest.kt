package com.alexgu.alexfocus

import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The app's own client code against a real copy of the server: the two must agree on every address. */
class ServerClientTest {
    private val password = "a long enough password"
    private var server: RealServer? = null
    private lateinit var anonymous: ServerClient
    private lateinit var client: ServerClient
    private lateinit var folder: File

    @Before
    fun setUp() {
        assumeTrue("Node and the server folder are needed for this test", RealServer.isAvailable())
        val running = RealServer.start()
        server = running
        running.setPassword(password)
        anonymous = ServerClient(running.address, null)
        client = ServerClient(running.address, anonymous.login(password, "Test phone"))
        folder = kotlin.io.path.createTempDirectory("alex-focus-client").toFile()
    }

    @After
    fun tearDown() {
        server?.close()
        if (::folder.isInitialized) folder.deleteRecursively()
    }

    @Test
    fun logsInWithTheRightPasswordOnly() {
        try {
            anonymous.login("not the password", "Test phone")
            fail("A wrong password must be refused")
        } catch (problem: ServerException) {
            assertEquals(401, problem.status)
            assertEquals("That password is not right.", problem.message)
        }
    }

    @Test
    fun theDashboardNeedsALogin() {
        try {
            anonymous.dashboard()
            fail("The dashboard must need a login")
        } catch (_: LoginNeededException) {
        }
    }

    @Test
    fun startsEmpty() {
        val dashboard = client.dashboard()
        assertTrue(dashboard.focus.isEmpty() && dashboard.jobs.isEmpty() && dashboard.zetamac.isEmpty())
        assertNull(dashboard.chess.username)
    }

    @Test
    fun aFocusSessionSentTwiceIsKeptOnce() {
        val session = FocusSession("phone-1", System.currentTimeMillis() - 60_000, 1500, 1800)
        client.sendFocus(session)
        client.sendFocus(session)
        val saved = client.dashboard().focus
        assertEquals(1, saved.size)
        assertEquals(1500, saved[0].seconds)
        assertEquals(1800, saved[0].plannedSeconds)
    }

    @Test
    fun sessionsLeftOnThePhoneReachTheServerAndAreMarkedSent() {
        val store = SessionStore(File(folder, "sessions.json"))
        val now = System.currentTimeMillis()
        store.add(FocusSession("a", now - 600_000, 300, 300))
        store.add(FocusSession("b", now - 300_000, 120, 600))
        val result = SessionSync.sendPending(store, client)
        assertEquals(2, result.sent)
        assertNull(result.problem)
        assertEquals(0, store.pending().size)
        assertEquals(setOf("a", "b"), client.dashboard().focus.map { it.id }.toSet())
    }

    @Test
    fun jobsCanBeAddedAndRemoved() {
        client.addJob("Acme", "Intern")
        client.addJob("Globex", "")
        val jobs = client.dashboard().jobs
        assertEquals(setOf("Acme", "Globex"), jobs.map { it.company }.toSet())
        client.deleteJob(jobs.first { it.company == "Acme" }.id)
        assertEquals(listOf("Globex"), client.dashboard().jobs.map { it.company })
    }

    @Test
    fun theServerRefusesAJobWithNoCompanyAndTheMessageComesThrough() {
        try {
            client.addJob("   ", "x")
            fail("An empty company must be refused")
        } catch (problem: ServerException) {
            assertEquals(400, problem.status)
            assertTrue(problem.message!!.contains("company", ignoreCase = true))
        }
    }

    @Test
    fun zetamacScoresCanBeAddedAndRemoved() {
        client.addZetamac(41)
        client.addZetamac(47)
        val scores = client.dashboard().zetamac
        assertEquals(setOf(41, 47), scores.map { it.score }.toSet())
        client.deleteZetamac(scores.first { it.score == 41 }.id)
        assertEquals(listOf(47), client.dashboard().zetamac.map { it.score })
    }

    @Test
    fun theChessNameIsSavedAndBadNamesAreRefused() {
        assertEquals("some_player", client.setChessUsername("some_player").chess.username)
        assertEquals("some_player", client.dashboard().chess.username)
        try {
            client.setChessUsername("a b")
            fail("A name with a space must be refused")
        } catch (problem: ServerException) {
            assertEquals(400, problem.status)
        }
    }

    @Test
    fun anUnreachableServerIsADescribedConnectionProblem() {
        val dead = ServerClient("http://127.0.0.1:1", "token")
        try {
            dead.dashboard()
            fail("Nothing is listening on port 1")
        } catch (problem: IOException) {
            assertTrue(ServerClient.describe(problem).startsWith("Could not reach the server"))
        }
        assertNotNull(ServerClient.describe(ServerException("x", 400)))
        assertFalse(ServerClient.describe(LoginNeededException()).isEmpty())
    }
}
