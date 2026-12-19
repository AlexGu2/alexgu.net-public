package com.alexgu.alexphotos

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.ServerSocket

class ServerRouteTest {
    private var server: RealServer? = null

    @After
    fun stopServer() {
        server?.close()
    }

    @Test
    fun theRegularAddressIsUsedUnlessThePrivateOneIsSetAndAnswering() {
        assertEquals("https://photos.example.net", routedAddress("https://photos.example.net", "", privateAnswers = true))
        assertEquals("https://photos.example.net", routedAddress("https://photos.example.net", "http://10.8.0.1:8080", privateAnswers = false))
        assertEquals("http://10.8.0.1:8080", routedAddress("https://photos.example.net", "http://10.8.0.1:8080", privateAnswers = true))
    }

    @Test
    fun anAddressThatIsEmptyOrHasNothingListeningDoesNotAnswerAndIsGivenUpOnQuickly() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val started = System.currentTimeMillis()
        assertFalse(privateAddressAnswers(""))
        assertFalse(privateAddressAnswers("http://127.0.0.1:$closedPort"))
        assertTrue("took ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 3_000)
    }

    @Test
    fun aRunningServerAnswers() {
        assumeTrue("Needs Node.js and the server folder", RealServer.isAvailable())
        val running = RealServer.start().also { server = it }
        assertTrue(privateAddressAnswers(running.address))
    }
}
