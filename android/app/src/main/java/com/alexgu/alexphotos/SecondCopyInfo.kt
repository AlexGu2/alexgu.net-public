package com.alexgu.alexphotos

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What the server says about its second copy of the pictures, kept on another drive. */
data class SecondCopyInfo(
    val configured: Boolean,
    val running: Boolean,
    /** When the last run finished, in milliseconds, or null if none has finished yet. */
    val finishedAt: Long?,
    val copied: Int,
    val alreadyThere: Int,
    val problems: Int,
    val firstProblem: String?,
) {
    companion object {
        val NOT_SET_UP = SecondCopyInfo(false, false, null, 0, 0, 0, null)
    }
}

/** One or two sentences for the Storage card about the second copy. */
fun describeSecondCopy(info: SecondCopyInfo, zone: ZoneId): String {
    if (!info.configured) {
        return "Not set up. On the PC that runs the server, set ALEX_PHOTOS_COPY_TO to a folder on another drive."
    }
    val finishedAt = info.finishedAt
        ?: return if (info.running) "Copying now…" else "Waiting for its first run."
    val whenText = TIME_FORMAT.withZone(zone).format(Instant.ofEpochMilli(finishedAt))
    val result = if (info.problems == 0) {
        val total = info.copied + info.alreadyThere
        val pictures = if (total == 1) "1 picture is" else "$total pictures are"
        "All $pictures in the second copy (checked $whenText)."
    } else {
        val problems = if (info.problems == 1) "1 problem" else "${info.problems} problems"
        "$whenText: $problems." + (info.firstProblem?.let { " $it" } ?: "")
    }
    return if (info.running) "$result Copying again now…" else result
}

private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
