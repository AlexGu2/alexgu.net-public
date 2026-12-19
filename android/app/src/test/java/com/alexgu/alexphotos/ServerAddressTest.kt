package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerAddressTest {
    @Test
    fun bareAddressGetsHttpAndTheDefaultPort() {
        assertEquals("http://192.168.1.20:8080", ServerAddress.normalize("192.168.1.20"))
        assertEquals("http://my-pc:8080", ServerAddress.normalize("  my-pc  "))
    }

    @Test
    fun anAddressWithAPortKeepsIt() {
        assertEquals("http://192.168.1.20:9000", ServerAddress.normalize("192.168.1.20:9000"))
        assertEquals("http://localhost:8080", ServerAddress.normalize("localhost:8080"))
    }

    @Test
    fun aFullAddressIsKeptAsTyped() {
        assertEquals("http://192.168.1.20:8080", ServerAddress.normalize("http://192.168.1.20:8080/"))
        assertEquals("https://photos.example.ts.net", ServerAddress.normalize("https://photos.example.ts.net"))
    }

    @Test
    fun nonsenseIsRejected() {
        assertNull(ServerAddress.normalize(""))
        assertNull(ServerAddress.normalize("   "))
        assertNull(ServerAddress.normalize("two words"))
        assertNull(ServerAddress.normalize("ftp://192.168.1.20"))
        assertNull(ServerAddress.normalize("http://"))
        assertNull(ServerAddress.normalize("192.168.1.20/some/path"))
    }
}
