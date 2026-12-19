package com.alexgu.alexphotos

import java.io.InputStream
import java.security.MessageDigest

/** What the Backup check found out about one picture on the phone. */
enum class CheckVerdict {
    /** The server's copy is byte for byte the same as the phone's. */
    VERIFIED,
    NOT_ON_SERVER,

    /** The server has a file with the same name, size and date, but its contents are not the same. */
    DIFFERENT,

    /** The phone could not read the file, so nothing can be said about it. */
    UNREADABLE,
}

object BackupCheck {
    /** The most pictures Free up space moves to the trash in one go; Android's approval screen handles a few hundred at a time. */
    const val FREE_UP_BATCH = 500
    private const val PIECE_BYTES = 64 * 1024

    /** The file fingerprint (SHA-256) as lowercase hex, read in small pieces so a big video never has to fit in memory. */
    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val piece = ByteArray(PIECE_BYTES)
        while (true) {
            val read = input.read(piece)
            if (read < 0) break
            digest.update(piece, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Compares the fingerprint of the phone's file with the one the server stored for the same picture. */
    fun judge(phoneSha256: String?, serverSha256: String?): CheckVerdict = when {
        phoneSha256 == null -> CheckVerdict.UNREADABLE
        serverSha256.isNullOrEmpty() -> CheckVerdict.NOT_ON_SERVER
        phoneSha256.equals(serverSha256, ignoreCase = true) -> CheckVerdict.VERIFIED
        else -> CheckVerdict.DIFFERENT
    }

    /** The verified pictures Free up space may remove now: at most [FREE_UP_BATCH] of them. */
    fun <T> freeUpBatch(verified: List<T>): List<T> = verified.take(FREE_UP_BATCH)
}
