package com.alexgu.alexfocus

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.IOException

/** Sends focus sessions and workouts that are still only on the phone to the server, whenever there is a connection. */
class SyncWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        val app = applicationContext.focusApp
        if (!app.settings.isLoggedIn) return Result.success()
        val client = app.settings.client()
        var problem = SessionSync.sendPending(app.sessions, client).problem
        try {
            app.lifts.workouts().filter { !it.uploaded }.forEach {
                client.sendWorkout(it)
                app.lifts.markUploaded(it)
            }
        } catch (failure: Exception) {
            problem = failure
        }
        // A lost connection is worth another try; a login problem only Alex can fix in Settings.
        return if (problem is IOException) Result.retry() else Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("send-focus-sessions", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
