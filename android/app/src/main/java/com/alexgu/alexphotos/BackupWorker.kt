package com.alexgu.alexphotos

import android.content.ContentResolver
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Starts and stops the background backup. */
object BackupScheduler {
    private const val WORK_NAME = "backup"

    const val AUTOMATIC_KEY = "automatic"

    /**
     * Backs up the given items, or everything on the phone when [ids] is null. An [automatic] backup, started by
     * itself after a new picture appeared, stays quiet when it goes well and only speaks up about a problem.
     */
    fun start(context: Context, ids: Set<Long>?, automatic: Boolean = false) {
        AppSettings(context).requestedIds = ids
        BackupProgress.begin()
        BackupProgress.show(UploadState.Running(0, 0, "", 0, 0))
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(workDataOf(AUTOMATIC_KEY to automatic))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    fun stop(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

/**
 * Uploads what the server does not have yet. It keeps going with the app closed (a notification shows it is
 * running). When the server cannot be reached it waits, checking every few seconds, and carries on from
 * exactly where it stopped as soon as the server answers again.
 */
class BackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    private val finished = AtomicBoolean(false)
    private val log by lazy { BackupLog(File(applicationContext.filesDir, BackupLog.FILE_NAME)) }

    /** Waiting is written once when it starts and once when it ends, not once for every file being sent. */
    private val waitingNoted = AtomicBoolean(false)

    override suspend fun getForegroundInfo(): ForegroundInfo {
        BackupNotifications.createChannel(applicationContext)
        return ForegroundInfo(
            BackupNotifications.PROGRESS_ID,
            BackupNotifications.progress(applicationContext, id, BackupProgress.state.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    override suspend fun doWork(): Result {
        val settings = AppSettings(applicationContext)
        if (settings.serverAddress.isEmpty()) return Result.failure()
        try {
            setForeground(getForegroundInfo())
        } catch (_: Exception) {
            // Android refuses to start the notification service while the app is in the background; the work
            // still runs, just without the notification.
        }
        withContext(Dispatchers.IO) { ServerRoute.refresh(settings) }
        val client = ServerClient(ServerRoute.address(settings), settings.authToken)
        try {
            backUp(client, settings.requestedIds)
        } catch (error: IOException) {
            // For example the server turning the phone away, or answering with a problem before any file is sent.
            finish(error.message ?: "The server answered with a problem.")
        } catch (stopped: CancellationException) {
            // Only a tap on Stop ends the backup for good; if Android paused it, it will be started again.
            if (stopReason == WorkInfo.STOP_REASON_CANCELLED_BY_APP) {
                finish("Stopped before everything was backed up.")
            } else {
                log.add("Paused by Android (reason code $stopReason); it will carry on later.")
            }
            throw stopped
        }
        return Result.success()
    }

    private suspend fun backUp(client: ServerClient, requestedIds: Set<Long>?) {
        val resolver = applicationContext.contentResolver
        val onPhone = withContext(Dispatchers.IO) { MediaLibrary.load(resolver) }
        val wanted = if (requestedIds == null) onPhone else onPhone.filter { it.id in requestedIds }

        val answers = withServer(client, 0, 0) { client.lookup(wanted.map { it.key() }) } ?: return
        val missing = wanted.filterIndexed { index, _ -> !answers[index] }
        if (!BackupProgress.countedAlreadyThere) {
            BackupProgress.alreadyThere = wanted.size - missing.size
            BackupProgress.countedAlreadyThere = true
        }

        val handledBefore = BackupProgress.uploaded + BackupProgress.failed
        val total = handledBefore + missing.size
        val tally = RunTally(handledBefore, total, missing.sumOf { it.size })
        val how = if (inputData.getBoolean(BackupScheduler.AUTOMATIC_KEY, false)) "automatic" else "started by you"
        val route = if (ServerRoute.isPrivate(AppSettings(applicationContext))) "private tunnel" else "regular address"
        log.add("Backup started ($how, via the $route): ${missing.size} of ${wanted.size} to send.")

        // Sending one file at a time leaves the connection idle during every round trip, so a few go at once.
        val nextToSend = AtomicInteger(0)
        val ended = AtomicBoolean(false)
        coroutineScope {
            repeat(minOf(PARALLEL_UPLOADS, missing.size)) {
                launch { sendFiles(client, resolver, missing, nextToSend, tally, ended) }
            }
        }
        if (ended.get()) return
        addMissingPreviews(client, onPhone)
        addMissingFolders(client, onPhone)
        finish(tally.problem)
    }

    /** Takes files from the shared list one after another until none are left or the backup has ended. */
    private suspend fun sendFiles(
        client: ServerClient,
        resolver: ContentResolver,
        missing: List<MediaItem>,
        nextToSend: AtomicInteger,
        tally: RunTally,
        ended: AtomicBoolean,
    ) {
        while (!ended.get()) {
            val index = nextToSend.getAndIncrement()
            if (index >= missing.size) return
            val item = missing[index]
            if (!waitForWifiIfNeeded(tally.done, tally.total)) {
                ended.set(true)
                return
            }
            var countedOfThisItem = 0L
            val report = { sentOfThisItem: Long ->
                val state = tally.sent(item.name, sentOfThisItem - countedOfThisItem)
                countedOfThisItem = sentOfThisItem
                if (state != null) {
                    BackupProgress.show(state)
                    BackupNotifications.update(applicationContext, id, state)
                }
            }
            report(0)
            try {
                val result = withServer(client, tally.done, tally.total) {
                    client.upload(item.asUploadSource(resolver), { isStopped }, report)
                }
                if (result == null) {
                    ended.set(true)
                    return
                }
                if (result.outcome == UploadOutcome.UPLOADED) {
                    BackupProgress.countUploaded()
                    sendPreview(client, item, result.itemId)
                    sendFolder(client, item, result.itemId)
                } else {
                    BackupProgress.countAlreadyThere()
                }
                tally.succeeded()
            } catch (error: NotLoggedInException) {
                finish("The server needs a login. Open Alex Photos and log in, then back up again.")
                ended.set(true)
                return
            } catch (error: IOException) {
                BackupProgress.countFailed()
                log.add("Failed ${item.name}: ${error.message}")
                val failuresInARow = tally.failed("${item.name}: ${error.message}")
                if (failuresInARow >= MAX_FAILURES_IN_A_ROW) {
                    // Files nobody has started are given up too.
                    BackupProgress.countFailed((missing.size - nextToSend.getAndSet(missing.size)).coerceAtLeast(0))
                    finish("Stopped after $MAX_FAILURES_IN_A_ROW files failed in a row. Last problem: ${tally.problem}")
                    ended.set(true)
                    return
                }
            }
            report(item.size) // a failed or already-backed-up file still counts, so the bar reaches the end
            tally.handledOne()
        }
    }

    /** Makes a small preview of an item and gives it to the server; a failure only means it is tried again next time. */
    private suspend fun sendPreview(client: ServerClient, item: MediaItem, itemId: Long) {
        withContext(Dispatchers.IO) {
            val jpeg = Thumbnails.make(applicationContext.contentResolver, item) ?: return@withContext
            try {
                client.uploadThumbnail(itemId, jpeg)
            } catch (_: IOException) {
                // The next backup finds items still without a preview and tries again.
            }
        }
    }

    /** Tells the server which folder a picture came from; a failure only means it is told again next time. */
    private suspend fun sendFolder(client: ServerClient, item: MediaItem, itemId: Long) {
        val folder = item.folder ?: return
        withContext(Dispatchers.IO) {
            try {
                client.setFolder(itemId, folder)
            } catch (_: IOException) {
                // The next backup finds items still without a folder and tries again.
            }
        }
    }

    /** Fills in the folder for backed-up items that have none, such as everything backed up before albums existed. */
    private suspend fun addMissingFolders(client: ServerClient, onPhone: List<MediaItem>) {
        if (mobileDataBlocksBackup()) return
        val onPhoneByKey = onPhone.associateBy { it.key() }
        val unlabelled = try {
            withContext(Dispatchers.IO) { allServerItems(client).filter { it.folder == null } }
        } catch (_: IOException) {
            return
        }
        for (serverItem in unlabelled) {
            if (isStopped) return
            val folder = onPhoneByKey[serverItem.key()]?.folder ?: continue
            try {
                withContext(Dispatchers.IO) { client.setFolder(serverItem.id, folder) }
            } catch (_: ConnectionLostException) {
                return
            } catch (_: IOException) {
                // This one is tried again next time.
            }
        }
    }

    /** Fills in previews for backed-up items that have none, such as everything backed up before previews existed. */
    private suspend fun addMissingPreviews(client: ServerClient, onPhone: List<MediaItem>) {
        val onPhoneByKey = onPhone.associateBy { it.key() }
        val missing = try {
            withContext(Dispatchers.IO) { itemsWithoutPreview(client) }
        } catch (_: IOException) {
            return
        }
        for ((index, serverItem) in missing.withIndex()) {
            // Previews are small, but they still use data; the next backup on Wi-Fi fills in the rest.
            if (isStopped || mobileDataBlocksBackup()) return
            if (index % PREVIEW_PROGRESS_STEP == 0) {
                val state = UploadState.PreparingPreviews(index, missing.size)
                BackupProgress.show(state)
                BackupNotifications.update(applicationContext, id, state)
            }
            val local = onPhoneByKey[serverItem.key()] ?: continue
            sendPreview(client, local, serverItem.id)
        }
    }

    private fun itemsWithoutPreview(client: ServerClient): List<ServerItem> = allServerItems(client).filter { !it.hasThumbnail }

    /** Everything the server lists, a page at a time. */
    private fun allServerItems(client: ServerClient): List<ServerItem> {
        val everything = mutableListOf<ServerItem>()
        while (true) {
            val page = client.listItems(PREVIEW_LIST_PAGE_SIZE, everything.size)
            everything += page.items
            if (page.items.isEmpty() || everything.size >= page.total) return everything
        }
    }

    /**
     * Runs [action]; if the server cannot be reached, waits for it to come back and tries again. Returns null
     * (after reporting) if the server stays away too long. Problems the server itself reports are thrown.
     */
    private suspend fun <T> withServer(client: ServerClient, done: Int, total: Int, action: () -> T): T? {
        while (true) {
            try {
                return interruptibly(client, action)
            } catch (_: ConnectionLostException) {
                if (!waitForServer(client, done, total)) {
                    finish("The server could not be reached for $GIVE_UP_AFTER_MINUTES minutes. Try again when it is back.")
                    return null
                }
            }
        }
    }

    /** Runs blocking [action]; if the backup is stopped meanwhile, the connection is cut so it ends at once. */
    private suspend fun <T> interruptibly(client: ServerClient, action: () -> T): T = coroutineScope {
        val finished = AtomicBoolean(false)
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                if (!finished.get()) client.abort()
            }
        }
        try {
            withContext(Dispatchers.IO) { action() }
        } finally {
            finished.set(true)
            watcher.cancel()
        }
    }

    private fun mobileDataBlocksBackup(): Boolean =
        mustWaitForWifi(isOnMobileData(applicationContext), AppSettings(applicationContext).backUpOnMobileData)

    /**
     * If the phone has moved onto mobile data that backups are not allowed to use, pauses until Wi-Fi is back (or the
     * setting is changed). Returns false, after reporting, if that takes too long.
     */
    private suspend fun waitForWifiIfNeeded(done: Int, total: Int): Boolean {
        if (!mobileDataBlocksBackup()) return true
        val state = UploadState.Waiting(done, total, forWifi = true)
        BackupProgress.show(state)
        BackupNotifications.update(applicationContext, id, state)
        var waited = 0L
        while (mobileDataBlocksBackup()) {
            if (waited >= GIVE_UP_AFTER_MINUTES * 60_000L) {
                finish("Waited $GIVE_UP_AFTER_MINUTES minutes for Wi-Fi. Back up again when you are on Wi-Fi.")
                return false
            }
            delay(WIFI_CHECK_MILLISECONDS)
            waited += WIFI_CHECK_MILLISECONDS
        }
        return true
    }

    private suspend fun waitForServer(client: ServerClient, done: Int, total: Int): Boolean {
        val state = UploadState.Waiting(done, total)
        if (waitingNoted.compareAndSet(false, true)) log.add("The server could not be reached; waiting for it to come back.")
        BackupProgress.show(state)
        BackupNotifications.update(applicationContext, id, state)
        var waited = 0L
        var pause = FIRST_CHECK_MILLISECONDS
        while (waited < GIVE_UP_AFTER_MINUTES * 60_000L) {
            delay(pause)
            waited += pause
            try {
                withContext(Dispatchers.IO) { client.itemCount() }
                if (waitingNoted.compareAndSet(true, false)) log.add("The server is reachable again; carrying on.")
                return true
            } catch (_: IOException) {
                pause = minOf(pause * 2, LONGEST_CHECK_MILLISECONDS)
            }
        }
        return false
    }

    private fun finish(problem: String?) {
        // Files are sent side by side, so several of them can find the same problem; the first report is the one shown.
        if (!finished.compareAndSet(false, true)) return
        val summary = BackupProgress.summary()
        log.add(
            "Backup ended: ${summary.uploaded} backed up, ${summary.alreadyThere} already there, ${summary.failed} failed" +
                (problem?.let { ". Problem: $it" } ?: "."),
        )
        if (problem == null) AppSettings(applicationContext).lastGoodBackupAt = System.currentTimeMillis()
        BackupProgress.show(UploadState.Finished(summary, problem))
        val quietSuccess = inputData.getBoolean(BackupScheduler.AUTOMATIC_KEY, false) && problem == null
        if (!quietSuccess) BackupNotifications.finished(applicationContext, summary, problem)
    }

    private companion object {
        const val PARALLEL_UPLOADS = 3
        const val MAX_FAILURES_IN_A_ROW = 5
        const val PREVIEW_PROGRESS_STEP = 10
        const val PREVIEW_LIST_PAGE_SIZE = 1000
        const val GIVE_UP_AFTER_MINUTES = 30L
        const val WIFI_CHECK_MILLISECONDS = 5_000L
        const val FIRST_CHECK_MILLISECONDS = 3_000L
        const val LONGEST_CHECK_MILLISECONDS = 20_000L
    }
}

/** The numbers the files being sent side by side share: how far along the whole backup is. */
internal class RunTally(private val handledBefore: Int, val total: Int, private val bytesTotal: Long) {
    private var handled = 0
    private var bytesDone = 0L
    private var shownPermille = -1
    private var failuresInARow = 0

    /** The last problem found, for the final message. */
    @get:Synchronized
    var problem: String? = null
        private set

    /** How many files have been dealt with, counting those from earlier tries of this backup. */
    val done: Int
        @Synchronized get() = handledBefore + handled

    /** Adds bytes just sent; returns what to show if the percentage moved, or null if it looks the same. */
    @Synchronized
    fun sent(name: String, moreBytes: Long): UploadState.Running? {
        bytesDone += moreBytes
        val permille = BackupNotifications.permille(bytesDone, bytesTotal)
        if (permille == shownPermille) return null
        shownPermille = permille
        return UploadState.Running(handledBefore + handled, total, name, bytesDone, bytesTotal)
    }

    @Synchronized
    fun handledOne() {
        handled++
    }

    @Synchronized
    fun succeeded() {
        failuresInARow = 0
    }

    /** Notes a problem; returns how many files in a row have now failed. */
    @Synchronized
    fun failed(description: String): Int {
        problem = description
        return ++failuresInARow
    }
}
