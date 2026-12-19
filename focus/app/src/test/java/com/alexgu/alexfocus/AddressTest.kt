package com.alexgu.alexfocus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressTest {
    @Test
    fun addsHttpsAndTidiesTheAddress() {
        assertEquals("https://dashboard.alexgu.net", Address.normalize("dashboard.alexgu.net"))
        assertEquals("https://dashboard.alexgu.net", Address.normalize("  https://Dashboard.alexgu.net/  "))
        assertEquals("https://dashboard.alexgu.net", Address.normalize("https://dashboard.alexgu.net/api/dashboard?x=1"))
    }

    @Test
    fun keepsAPort() {
        assertEquals("https://example.com:8443", Address.normalize("https://example.com:8443/path"))
    }

    @Test
    fun refusesPlainHttpExceptToThePhoneItself() {
        assertNull(Address.normalize("http://dashboard.alexgu.net"))
        assertEquals("http://127.0.0.1:8123", Address.normalize("http://127.0.0.1:8123"))
        assertEquals("http://localhost:8123", Address.normalize("http://localhost:8123/"))
        assertEquals("http://10.0.2.2:8123", Address.normalize("http://10.0.2.2:8123"))
    }

    @Test
    fun refusesNonsense() {
        assertNull(Address.normalize(""))
        assertNull(Address.normalize("   "))
        assertNull(Address.normalize("ftp://example.com"))
        assertNull(Address.normalize("https://"))
        assertNull(Address.normalize("not a web address"))
    }
}
