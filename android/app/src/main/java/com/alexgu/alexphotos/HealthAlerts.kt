package com.alexgu.alexphotos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Once a day, even with the app closed, checks that backups are still happening and the server has room, and says if not. */
object HealthAlerts {
    private const val WORK_NAME = "health-alerts"
    private const val CHANNEL_ID = "health"
    private const val NOTIFICATION_ID = 3

    /** Starts the daily check if alerts are on and a server is chosen; stops it if not. */
    fun update(context: Context) {
        val settings = AppSettings(context)
        val manager = WorkManager.getInstance(context)
        if (!settings.healthAlerts || settings.serverAddress.isEmpty()) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<HealthWorker>(1, TimeUnit.DAYS).build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    internal fun notify(context: Context, warnings: List<String>) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Backup warnings", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tells you when backups have stopped happening or the server is running out of room."
            },
        )
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("Alex Photos needs a look")
            .setContentText(warnings.first())
            .setStyle(Notification.BigTextStyle().bigText(warnings.joinToString("\n")))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}

class HealthWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val settings = AppSettings(applicationContext)
        if (!settings.healthAlerts || settings.serverAddress.isEmpty()) return Result.success()
        ServerRoute.refresh(settings)
        val stats = try {
            ServerClient(ServerRoute.address(settings), settings.authToken).stats()
        } catch (_: IOException) {
            null // Offline or the server is off: only the age of the last backup can be judged.
        }
        val lastGood = settings.lastGoodBackupAt.takeIf { it > 0 }
        val warnings = HealthCheck.warnings(lastGood, System.currentTimeMillis(), stats)
        if (warnings.isNotEmpty()) HealthAlerts.notify(applicationContext, warnings)
        return Result.success()
    }
}
