package com.alexgu.alexphotos

import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * A short written record of what each backup did, kept on the phone so a failure leaves something to read. It holds
 * only the newest [maxLines] lines. Several files are sent at once, so adding a line is done one at a time.
 */
class BackupLog(
    private val file: File,
    private val maxLines: Int = DEFAULT_MAX_LINES,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)

    @Synchronized
    fun add(message: String) {
        val oneLine = message.replace(Regex("\\s*[\\r\\n]+\\s*"), " ")
        val line = "${timeFormat.format(Instant.ofEpochMilli(clock()))}  $oneLine"
        try {
            val kept = (readLines() + line).takeLast(maxLines)
            file.writeText(kept.joinToString("\n", postfix = "\n"))
        } catch (_: IOException) {
            // The log is only a help for finding problems; failing to write to it must never stop a backup.
        }
    }

    /** The recorded lines, newest first. */
    @Synchronized
    fun lines(): List<String> = readLines().asReversed()

    @Synchronized
    fun clear() {
        file.delete()
    }

    private fun readLines(): List<String> =
        try {
            if (file.exists()) file.readLines().filter { it.isNotEmpty() } else emptyList()
        } catch (_: IOException) {
            emptyList()
        }

    companion object {
        const val DEFAULT_MAX_LINES = 500
        const val FILE_NAME = "backup-log.txt"

        /** When the newest backup ended ("2026-11-02 14:03:11"), from [lines] newest first as [lines] returns them; null if none has. */
        fun lastBackupEnd(lines: List<String>): String? =
            lines.firstOrNull { "  Backup ended:" in it }?.substringBefore("  ")
    }
}
