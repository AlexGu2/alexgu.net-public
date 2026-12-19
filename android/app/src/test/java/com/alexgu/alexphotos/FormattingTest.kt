package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test

class FormattingTest {
    @Test
    fun sizesUseTheUnitsAPhoneShows() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("999 B", formatBytes(999))
        assertEquals("13 KB", formatBytes(12_500))
        assertEquals("4.2 MB", formatBytes(4_200_000))
        assertEquals("22.43 GB", formatBytes(22_430_000_000))
    }
}
