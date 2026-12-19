package com.alexgu.alexphotos

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneOffset

class BackupLogTest {
    private lateinit var folder: File
    private var now = Instant.parse("2026-11-02T14:03:11Z").toEpochMilli()

    @Before
    fun makeFolder() {
        folder = Files.createTempDirectory("alex-photos-log").toFile()
    }

    @After
    fun removeFolder() {
        folder.deleteRecursively()
    }

    private fun log(maxLines: Int = BackupLog.DEFAULT_MAX_LINES, file: File = File(folder, "backup-log.txt")) =
        BackupLog(file, maxLines, clock = { now }, zone = ZoneOffset.UTC)

    @Test
    fun aLogThatNothingHasBeenWrittenToIsEmpty() {
        assertEquals(emptyList<String>(), log().lines())
    }

    @Test
    fun eachLineStartsWithTheDateAndTimeAndComesBackNewestFirst() {
        val log = log()
        log.add("Backup started: 3 files to send.")
        now += 5_000
        log.add("Failed IMG_1.jpg: The connection to the server was lost.")

        assertEquals(
            listOf(
                "2026-11-02 14:03:16  Failed IMG_1.jpg: The connection to the server was lost.",
                "2026-11-02 14:03:11  Backup started: 3 files to send.",
            ),
            log.lines(),
        )
    }

    @Test
    fun whatWasWrittenIsStillThereForALaterRunOfTheApp() {
        log().add("Backup started: 1 file to send.")
        assertEquals(1, log().lines().size)
    }

    @Test
    fun onlyTheNewestLinesAreKeptSoTheFileCannotGrowForever() {
        val log = log(maxLines = 3)
        for (number in 1..10) log.add("line $number")

        assertEquals(listOf("line 10", "line 9", "line 8"), log.lines().map { it.substringAfter("  ") })
        assertEquals(3, File(folder, "backup-log.txt").readLines().size)
    }

    @Test
    fun aMessageWithLineBreaksStaysOneLine() {
        val log = log()
        log.add("Failed a.jpg: first\nsecond\r\nthird")

        assertEquals(1, log.lines().size)
        assertTrue(log.lines().single().endsWith("Failed a.jpg: first second third"))
    }

    @Test
    fun clearingEmptiesTheLog() {
        val log = log()
        log.add("one")
        log.clear()
        assertEquals(emptyList<String>(), log.lines())
    }

    @Test
    fun theLastBackupEndIsTheNewestEndedLine() {
        val log = log()
        log.add("Backup started: 2 files to send.")
        log.add("Backup ended: 2 backed up, 0 already there, 0 failed.")
        now += 3_600_000
        log.add("Backup started: 1 file to send.")

        assertEquals("2026-11-02 14:03:11", BackupLog.lastBackupEnd(log.lines()))
    }

    @Test
    fun noEndedBackupMeansNoLastBackupTime() {
        val log = log()
        log.add("Backup started: 2 files to send.")
        assertEquals(null, BackupLog.lastBackupEnd(log.lines()))
        assertEquals(null, BackupLog.lastBackupEnd(emptyList()))
    }
}
