package com.alexgu.alexphotos

import android.content.Context
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration

/**
 * Backs up new pictures by themselves. While the setting is on, Android wakes [AutoBackupWorker] shortly after the
 * phone's photos or videos change (a new picture was taken, for example), and only when the connection is one backups
 * are allowed to use. Android keeps this watch across restarts, so the app does not need to be open.
 */
object AutoBackup {
    private const val WORK_NAME = "auto-backup"
    private val QUIET_TIME_BEFORE_RUNNING = Duration.ofSeconds(30)
    private val LONGEST_WAIT_BEFORE_RUNNING = Duration.ofMinutes(2)

    /** Starts watching for new pictures if automatic backup is on and a server is chosen; stops watching if not. */
    fun update(context: Context) = schedule(context, afterARun = false)

    internal fun schedule(context: Context, afterARun: Boolean) {
        val settings = AppSettings(context)
        val manager = WorkManager.getInstance(context)
        if (!settings.autoBackup || settings.serverAddress.isEmpty()) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }
        val network = if (settings.backUpOnMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(network)
            .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
            .addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
            .setTriggerContentUpdateDelay(QUIET_TIME_BEFORE_RUNNING)
            .setTriggerContentMaxDelay(LONGEST_WAIT_BEFORE_RUNNING)
            .build()
        val request = OneTimeWorkRequestBuilder<AutoBackupWorker>().setConstraints(constraints).build()
        // From inside a run, the next watch is queued behind it; replacing would cancel the run that is queueing it.
        val policy = if (afterARun) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        manager.enqueueUniqueWork(WORK_NAME, policy, request)
    }
}

class AutoBackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val settings = AppSettings(applicationContext)
        if (settings.autoBackup && settings.serverAddress.isNotEmpty()) {
            BackupScheduler.start(applicationContext, null, automatic = true)
        }
        AutoBackup.schedule(applicationContext, afterARun = true)
        return Result.success()
    }
}
