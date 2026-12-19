package com.alexgu.alexphotos

import java.io.File

/**
 * Keeps the server's small preview pictures on the phone's storage, so pictures that are only on the server show up
 * at once the next time (and without using data) instead of being downloaded again. Android may clear a cache folder
 * when the phone runs short of space, which only means previews are downloaded again.
 */
class PreviewDiskCache(private val folder: File, private val maxBytes: Long = DEFAULT_MAX_BYTES) {
    private var writesSinceTrim = 0

    private fun fileFor(serverId: Long) = File(folder, "$serverId.jpg")

    fun get(serverId: Long): ByteArray? =
        try {
            fileFor(serverId).takeIf { it.isFile }?.readBytes()
        } catch (_: Exception) {
            null
        }

    fun put(serverId: Long, bytes: ByteArray) {
        try {
            folder.mkdirs()
            val temporary = File(folder, "$serverId.part")
            temporary.writeBytes(bytes)
            // Written under another name first, so a half-written file is never read as a picture.
            if (!temporary.renameTo(fileFor(serverId))) temporary.delete()
            if (++writesSinceTrim >= TRIM_EVERY_WRITES) trim()
        } catch (_: Exception) {
            // A full disk or a cleared folder only means this preview is fetched again next time.
        }
    }

    /** Deletes the oldest previews until the folder is comfortably below its limit. */
    fun trim() {
        writesSinceTrim = 0
        val files = folder.listFiles { file -> file.name.endsWith(".jpg") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes * TRIM_TO_FRACTION) break
            total -= file.length()
            file.delete()
        }
    }

    private companion object {
        const val DEFAULT_MAX_BYTES = 150L * 1024 * 1024
        const val TRIM_EVERY_WRITES = 25
        const val TRIM_TO_FRACTION = 0.8
    }
}
