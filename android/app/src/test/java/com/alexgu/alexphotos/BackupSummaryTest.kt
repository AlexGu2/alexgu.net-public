package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupSummaryTest {
    @Test
    fun summaryNamesEveryOutcome() {
        assertEquals("3 backed up, 1 already there, 0 failed", BackupSummary(3, 1, 0).text())
        assertEquals("0 backed up, 0 already there, 2 failed", BackupSummary(0, 0, 2).text())
    }
}
