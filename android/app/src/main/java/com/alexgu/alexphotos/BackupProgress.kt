package com.alexgu.alexphotos

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface UploadState {
    data object Idle : UploadState

    /** [bytesDone] and [bytesTotal] cover the whole backup, so the bar fills steadily across many files. */
    data class Running(
        val done: Int,
        val total: Int,
        val currentName: String,
        val bytesDone: Long,
        val bytesTotal: Long,
    ) : UploadState

    /** Making and sending the small preview pictures that the Backed up tab shows. */
    data class PreparingPreviews(val done: Int, val total: Int) : UploadState

    /**
     * The connection dropped, or (with [forWifi]) the phone moved onto mobile data that backups are not allowed to
     * use; the backup carries on by itself when the connection or Wi-Fi returns.
     */
    data class Waiting(val done: Int, val total: Int, val forWifi: Boolean = false) : UploadState {
        val reason: String get() = if (forWifi) "Waiting for Wi-Fi…" else "Waiting for the connection…"
    }

    data class Finished(val summary: BackupSummary, val problem: String?) : UploadState
}

/**
 * What the background backup is doing, shared with the screen. The backup runs in the same app process,
 * so a simple shared value is enough, and the screen simply shows whatever it currently holds.
 */
object BackupProgress {
    private val current = MutableStateFlow<UploadState>(UploadState.Idle)
    val state: StateFlow<UploadState> = current

    /** Counts for one whole backup, kept across automatic retries so the final summary is complete. */
    var uploaded = 0
    var alreadyThere = 0
    var failed = 0
    var countedAlreadyThere = false

    fun begin() {
        uploaded = 0
        alreadyThere = 0
        failed = 0
        countedAlreadyThere = false
        current.value = UploadState.Idle
    }

    /** Several files are sent at once, so these are counted one at a time. */
    @Synchronized
    fun countUploaded() {
        uploaded++
    }

    @Synchronized
    fun countAlreadyThere() {
        alreadyThere++
    }

    @Synchronized
    fun countFailed(howMany: Int = 1) {
        failed += howMany
    }

    fun summary() = BackupSummary(uploaded, alreadyThere, failed)

    fun show(state: UploadState) {
        current.value = state
    }

    fun dismiss() {
        if (current.value is UploadState.Finished) current.value = UploadState.Idle
    }
}
