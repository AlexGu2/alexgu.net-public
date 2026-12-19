package com.alexgu.alexphotos

/** When the phone is nearly full and backed-up pictures could make room, the Library offers to free some up. */
object StorageNudge {
    const val LOW_PERCENT = 10
    const val LOW_BYTES = 2_000_000_000L

    /** How long "Not now" keeps the card away. */
    const val QUIET_AFTER_DISMISSING_MILLISECONDS = 24L * 60 * 60 * 1000

    /** True when free space is under [LOW_PERCENT] of the phone or under [LOW_BYTES]. */
    fun isLow(freeBytes: Long, totalBytes: Long): Boolean =
        totalBytes > 0 && (freeBytes * 100 < totalBytes * LOW_PERCENT || freeBytes < LOW_BYTES)

    /** The card shows only when the phone is low, something backed up could be removed, and it was not dismissed lately. */
    fun shouldShow(
        freeBytes: Long,
        totalBytes: Long,
        backedUpBytesOnPhone: Long,
        dismissedAt: Long,
        now: Long,
    ): Boolean = isLow(freeBytes, totalBytes) && backedUpBytesOnPhone > 0 &&
        now - dismissedAt >= QUIET_AFTER_DISMISSING_MILLISECONDS

    fun message(freeBytes: Long, backedUpBytesOnPhone: Long): String =
        "Your phone is almost full (${formatBytes(freeBytes)} free). ${formatBytes(backedUpBytesOnPhone)} of what is on it " +
            "is backed up and could be removed."
}
