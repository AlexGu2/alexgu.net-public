package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

class BackupCheckTest {
    @Test
    fun theFingerprintOfAbcIsTheKnownSha256() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            BackupCheck.sha256Hex(ByteArrayInputStream("abc".toByteArray())),
        )
    }

    @Test
    fun theFingerprintOfSomethingBiggerThanOnePieceMatchesToo() {
        val big = ByteArray(300_000) { (it % 251).toByte() }
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(big).joinToString("") { "%02x".format(it) }
        assertEquals(expected, BackupCheck.sha256Hex(ByteArrayInputStream(big)))
    }

    @Test
    fun sameFingerprintOnBothSidesIsVerifiedEvenIfOneIsCapitalised() {
        assertEquals(CheckVerdict.VERIFIED, BackupCheck.judge("abc123", "abc123"))
        assertEquals(CheckVerdict.VERIFIED, BackupCheck.judge("abc123", "ABC123"))
    }

    @Test
    fun aDifferentFingerprintIsReportedAsDifferent() {
        assertEquals(CheckVerdict.DIFFERENT, BackupCheck.judge("abc123", "def456"))
    }

    @Test
    fun noServerCopyIsReportedAsNotOnServer() {
        assertEquals(CheckVerdict.NOT_ON_SERVER, BackupCheck.judge("abc123", null))
        assertEquals(CheckVerdict.NOT_ON_SERVER, BackupCheck.judge("abc123", ""))
    }

    @Test
    fun aFileThePhoneCouldNotReadIsNeverCalledVerified() {
        assertEquals(CheckVerdict.UNREADABLE, BackupCheck.judge(null, "abc123"))
        assertEquals(CheckVerdict.UNREADABLE, BackupCheck.judge(null, null))
    }

    @Test
    fun freeUpTakesAtMostOneBatchAtATime() {
        val verified = (1..(BackupCheck.FREE_UP_BATCH + 40)).toList()
        assertEquals(BackupCheck.FREE_UP_BATCH, BackupCheck.freeUpBatch(verified).size)
        assertEquals(verified.take(BackupCheck.FREE_UP_BATCH), BackupCheck.freeUpBatch(verified))
    }

    @Test
    fun freeUpOfAFewTakesAllOfThem() {
        val few = listOf(1, 2)
        assertEquals(few, BackupCheck.freeUpBatch(few))
    }
}
