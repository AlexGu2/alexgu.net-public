package com.alexgu.alexphotos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.WorkManager
import java.util.UUID

object BackupNotifications {
    private const val CHANNEL_ID = "backup"
    const val PROGRESS_ID = 1
    private const val FINISHED_ID = 2
    private const val PERMILLE = 1000

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL_ID, "Backup", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Shows the progress of backing up your photos and videos."
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** Progress in thousandths (0 to 1000), fine enough that a single large video still moves the bar. */
    fun permille(done: Long, total: Long): Int =
        if (total <= 0) 0 else (done * PERMILLE / total).toInt().coerceIn(0, PERMILLE)

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    fun progress(context: Context, workId: UUID, state: UploadState): Notification {
        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Backing up your photos")
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Stop",
                    WorkManager.getInstance(context).createCancelPendingIntent(workId),
                ).build(),
            )
        when (state) {
            is UploadState.Running -> builder
                .setContentText("${state.done + 1} of ${state.total}: ${state.currentName}")
                .setProgress(PERMILLE, permille(state.bytesDone, state.bytesTotal), false)
            is UploadState.PreparingPreviews -> builder
                .setContentText("Preparing previews… ${state.done} of ${state.total}")
                .setProgress(state.total, state.done, false)
            is UploadState.Waiting -> builder
                .setContentText("${state.reason} ${state.done} of ${state.total} done")
                .setProgress(0, 0, true)
            else -> builder.setContentText("Getting ready…").setProgress(0, 0, true)
        }
        return builder.build()
    }

    fun update(context: Context, workId: UUID, state: UploadState) {
        context.getSystemService(NotificationManager::class.java).notify(PROGRESS_ID, progress(context, workId, state))
    }

    fun finished(context: Context, summary: BackupSummary, problem: String?) {
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(if (problem == null) "Backup finished" else "Backup stopped")
            .setContentText(summary.text())
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(FINISHED_ID, notification)
    }
}
