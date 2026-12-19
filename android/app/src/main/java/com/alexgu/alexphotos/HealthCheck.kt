package com.alexgu.alexphotos

/** The things worth a notification when nobody is looking at the app: a backup that has stopped happening, a full disk. */
object HealthCheck {
    const val STALE_AFTER_DAYS = 7
    const val LOW_DISK_PERCENT = 10
    private const val MILLISECONDS_PER_DAY = 24L * 60 * 60 * 1000

    /**
     * What to warn about. [lastGoodBackupAt] is when a backup last finished without a problem (null if never, which is
     * not warned about because nothing has been started yet); [stats] is null when the server could not be reached.
     */
    fun warnings(lastGoodBackupAt: Long?, now: Long, stats: ServerStats?): List<String> = buildList {
        if (lastGoodBackupAt != null) {
            val days = (now - lastGoodBackupAt) / MILLISECONDS_PER_DAY
            if (days >= STALE_AFTER_DAYS) add("No backup has finished in $days days. Open the app and check why.")
        }
        if (stats != null && stats.diskTotalBytes > 0) {
            val freePercent = stats.diskFreeBytes * 100 / stats.diskTotalBytes
            if (freePercent < LOW_DISK_PERCENT) {
                add("The server's disk is almost full ($freePercent% free). Free up room before the next backup.")
            }
        }
    }
}
