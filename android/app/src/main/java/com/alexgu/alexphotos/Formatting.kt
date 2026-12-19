package com.alexgu.alexphotos

import java.util.Locale

/** For example 340 gives "340 B", 12_500 gives "13 KB", 4_200_000 gives "4.2 MB", 1_500_000_000 gives "1.50 GB". */
fun formatBytes(bytes: Long): String = when {
    bytes < 1_000L -> "$bytes B"
    bytes < 1_000_000L -> String.format(Locale.US, "%.0f KB", bytes / 1_000.0)
    bytes < 1_000_000_000L -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
    else -> String.format(Locale.US, "%.2f GB", bytes / 1_000_000_000.0)
}
