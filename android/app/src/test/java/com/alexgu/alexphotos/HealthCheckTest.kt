package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthCheckTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private fun disk(freePercent: Int) =
        ServerStats(items = 1, backedUpBytes = 1, diskFreeBytes = freePercent * 10L, diskTotalBytes = 1000L)

    @Test
    fun aRecentBackupAndPlentyOfRoomMeansNothingToSay() {
        assertEquals(emptyList<String>(), HealthCheck.warnings(now - 2 * day, now, disk(50)))
    }

    @Test
    fun noBackupYetIsNotWarnedAbout() {
        assertEquals(emptyList<String>(), HealthCheck.warnings(null, now, disk(50)))
    }

    @Test
    fun aBackupJustUnderAWeekOldIsFineButEightDaysIsNot() {
        assertEquals(emptyList<String>(), HealthCheck.warnings(now - 6 * day - day / 2, now, null))
        assertEquals(
            listOf("No backup has finished in 8 days. Open the app and check why."),
            HealthCheck.warnings(now - 8 * day, now, null),
        )
    }

    @Test
    fun aNearlyFullServerDiskIsWarnedAbout() {
        val warnings = HealthCheck.warnings(now - day, now, disk(5))
        assertEquals(1, warnings.size)
        assertTrue(warnings.single(), "5%" in warnings.single())
    }

    @Test
    fun exactlyTenPercentFreeIsStillFine() {
        assertEquals(emptyList<String>(), HealthCheck.warnings(now - day, now, disk(10)))
    }

    @Test
    fun anUnreachableServerSaysNothingAboutItsDisk() {
        assertEquals(emptyList<String>(), HealthCheck.warnings(now - day, now, null))
    }

    @Test
    fun aServerThatReportsNoDiskSizeIsNotWarnedAbout() {
        val strange = ServerStats(items = 0, backedUpBytes = 0, diskFreeBytes = 0, diskTotalBytes = 0)
        assertEquals(emptyList<String>(), HealthCheck.warnings(now - day, now, strange))
    }

    @Test
    fun bothProblemsAreReportedTogether() {
        assertEquals(2, HealthCheck.warnings(now - 10 * day, now, disk(3)).size)
    }
}
