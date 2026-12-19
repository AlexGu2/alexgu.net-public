package com.alexgu.alexphotos

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface ServerStatus {
    data object NotSet : ServerStatus
    data object Checking : ServerStatus
    data object LoginNeeded : ServerStatus
    data class Connected(val itemsOnServer: Int) : ServerStatus
    data class Failed(val message: String) : ServerStatus
}

/** Where the Backup check is: not started, going through the phone's files, done, or stopped by a problem. */
sealed interface CheckState {
    data object Idle : CheckState
    data class Running(val done: Int, val total: Int) : CheckState
    data class Finished(
        /** The pictures whose server copy is exactly the same, ready for Free up space. */
        val verified: List<MediaItem>,
        val notOnServer: Int,
        val different: Int,
        val unreadable: Int,
    ) : CheckState
    data class Failed(val message: String) : CheckState
}

/** One set of identical pictures on the phone: the one to keep, and the extra copies. */
data class DuplicateGroup(val keep: MediaItem, val extras: List<MediaItem>)

/** Where Find duplicates is: not started, reading files, done, or stopped by a problem. */
sealed interface DuplicateState {
    data object Idle : DuplicateState
    data class Running(val done: Int, val total: Int) : DuplicateState
    data class Finished(val groups: List<DuplicateGroup>) : DuplicateState
}

class BackupViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = AppSettings(application)
    private val resolver = application.contentResolver

    var serverAddress by mutableStateOf(settings.serverAddress)
        private set
    var addressProblem by mutableStateOf<String?>(null)
        private set

    /** The optional second address inside a WireGuard tunnel; empty when not used. */
    var privateAddress by mutableStateOf(settings.privateAddress)
        private set
    var privateAddressProblem by mutableStateOf<String?>(null)
        private set

    /** The address requests actually go to right now: [privateAddress] while it answers, otherwise [serverAddress]. */
    var activeAddress by mutableStateOf(ServerRoute.address(settings))
        private set
    var serverStatus by mutableStateOf<ServerStatus>(
        if (serverAddress.isEmpty()) ServerStatus.NotSet else ServerStatus.Checking,
    )
        private set
    var loginProblem by mutableStateOf<String?>(null)
        private set
    var loggingIn by mutableStateOf(false)
        private set
    var hasMediaAccess by mutableStateOf(false)
        private set
    var loadingLibrary by mutableStateOf(false)
        private set
    var items by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var backedUpIds by mutableStateOf<Set<Long>>(emptySet())
        private set
    var uploadState by mutableStateOf<UploadState>(BackupProgress.state.value)
        private set

    /** Whether the phone is on mobile data right now; kept up to date as the connection changes. */
    var onMobileData by mutableStateOf(isOnMobileData(application))
        private set
    var backUpOnMobileData by mutableStateOf(settings.backUpOnMobileData)
        private set
    var browseOnMobileData by mutableStateOf(settings.browseOnMobileData)
        private set

    val backupMustWaitForWifi: Boolean get() = mustWaitForWifi(onMobileData, backUpOnMobileData)
    val browsingMustWaitForWifi: Boolean get() = mustWaitForWifi(onMobileData, browseOnMobileData)

    private val connectivity = application.getSystemService(ConnectivityManager::class.java)
    private val connectionWatcher = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            onMobileData = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }

        override fun onLost(network: Network) {
            onMobileData = isOnMobileData(application)
        }
    }

    /** True from the moment Stop is tapped until the backup has really ended, so the button can say so. */
    var stopping by mutableStateOf(false)
        private set

    var autoBackup by mutableStateOf(settings.autoBackup)
        private set

    /** What the server holds and how much room it has, as of the last time Settings was opened; null until known. */
    var serverStats by mutableStateOf<ServerStats?>(null)
        private set

    fun loadStats() {
        if (serverStatus !is ServerStatus.Connected) return
        viewModelScope.launch {
            serverStats = try {
                withContext(Dispatchers.IO) { ServerClient(activeAddress, settings.authToken).stats() }
            } catch (_: IOException) {
                null
            }
        }
    }

    var duplicateState by mutableStateOf<DuplicateState>(DuplicateState.Idle)
        private set
    private var duplicateJob: Job? = null

    /** Finds pictures on the phone that are byte-for-byte copies of each other. Only same-size files are read in full. */
    fun findDuplicates() {
        if (duplicateState is DuplicateState.Running) return
        val everything = items
        duplicateState = DuplicateState.Running(0, 0)
        duplicateJob = viewModelScope.launch {
            try {
                val groups = withContext(Dispatchers.IO) {
                    val candidates = Duplicates.sameSizeGroups(everything) { it.size }
                    val total = candidates.sumOf { it.size }
                    var done = 0
                    val fingerprints = HashMap<Long, String?>()
                    for (group in candidates) {
                        for (item in group) {
                            currentCoroutineContext().ensureActive()
                            fingerprints[item.id] = try {
                                item.asUploadSource(resolver).open().use { BackupCheck.sha256Hex(it) }
                            } catch (_: IOException) {
                                null
                            } catch (_: SecurityException) {
                                null
                            }
                            done++
                            duplicateState = DuplicateState.Running(done, total)
                        }
                    }
                    Duplicates.identicalGroups(candidates) { fingerprints[it.id] }.map { group ->
                        val (keep, extras) = Duplicates.keepAndExtras(group, { it.takenAt }, { it.name })
                        DuplicateGroup(keep, extras)
                    }
                }
                duplicateState = DuplicateState.Finished(groups)
            } catch (cancelled: CancellationException) {
                duplicateState = DuplicateState.Idle
                throw cancelled
            }
        }
    }

    fun stopFindingDuplicates() {
        duplicateJob?.cancel()
    }

    fun clearDuplicates() {
        duplicateState = DuplicateState.Idle
    }

    var checkState by mutableStateOf<CheckState>(CheckState.Idle)
        private set
    private var checkJob: Job? = null

    /** Reads every picture on the phone, fingerprints it, and compares it with the server's copy. Nothing is changed. */
    fun startCheck() {
        if (checkState is CheckState.Running || serverStatus !is ServerStatus.Connected) return
        val toCheck = items
        checkState = CheckState.Running(0, toCheck.size)
        checkJob = viewModelScope.launch {
            try {
                val finished = withContext(Dispatchers.IO) { runCheck(toCheck) }
                backupLog.add(
                    "Backup check: ${finished.verified.size} verified, ${finished.notOnServer} not on the server, " +
                        "${finished.different} different, ${finished.unreadable} unreadable.",
                )
                loadLog()
                checkState = finished
            } catch (cancelled: CancellationException) {
                checkState = CheckState.Idle
                throw cancelled
            } catch (error: IOException) {
                backupLog.add("Backup check stopped: ${error.message}")
                loadLog()
                checkState = CheckState.Failed(error.message ?: "The check could not finish.")
            }
        }
    }

    private suspend fun runCheck(toCheck: List<MediaItem>): CheckState.Finished {
        val client = ServerClient(activeAddress, settings.authToken)
        val onServer = mutableMapOf<FileKey, MutableList<String>>()
        var offset = 0
        do {
            val page = client.listItems(CHECK_PAGE_SIZE, offset)
            for (item in page.items) onServer.getOrPut(item.key()) { mutableListOf() }.add(item.sha256)
            offset += page.items.size
        } while (page.items.isNotEmpty() && offset < page.total)

        val verified = mutableListOf<MediaItem>()
        var notOnServer = 0
        var different = 0
        var unreadable = 0
        for ((index, item) in toCheck.withIndex()) {
            currentCoroutineContext().ensureActive()
            val serverCopies = onServer[item.key()]
            if (serverCopies == null) {
                notOnServer++
            } else {
                val phoneSha = try {
                    item.asUploadSource(resolver).open().use { BackupCheck.sha256Hex(it) }
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
                val serverSha = serverCopies.firstOrNull { it.equals(phoneSha, ignoreCase = true) } ?: serverCopies.first()
                when (BackupCheck.judge(phoneSha, serverSha)) {
                    CheckVerdict.VERIFIED -> verified += item
                    CheckVerdict.NOT_ON_SERVER -> notOnServer++
                    CheckVerdict.DIFFERENT -> different++
                    CheckVerdict.UNREADABLE -> unreadable++
                }
            }
            if (index % CHECK_PROGRESS_EVERY == 0 || index == toCheck.lastIndex) checkState = CheckState.Running(index + 1, toCheck.size)
        }
        return CheckState.Finished(verified, notOnServer, different, unreadable)
    }

    fun stopCheck() {
        checkJob?.cancel()
    }

    /** Forgets the result, for example after the verified pictures have been removed from the phone. */
    fun clearCheck() {
        checkState = CheckState.Idle
    }

    private var phoneFreeBytes by mutableLongStateOf(0L)
    private var phoneTotalBytes by mutableLongStateOf(0L)
    private var nudgeDismissedAt by mutableLongStateOf(settings.storageNudgeDismissedAt)

    private fun readPhoneStorage() {
        val data = StatFs(Environment.getDataDirectory().path)
        phoneFreeBytes = data.availableBytes
        phoneTotalBytes = data.totalBytes
    }

    /** What the low-storage card says, or null while it should stay hidden. */
    val storageNudgeMessage: String?
        get() {
            val backedUpBytes = items.filter { it.id in backedUpIds }.sumOf { it.size }
            val show = StorageNudge.shouldShow(phoneFreeBytes, phoneTotalBytes, backedUpBytes, nudgeDismissedAt, System.currentTimeMillis())
            return if (show) StorageNudge.message(phoneFreeBytes, backedUpBytes) else null
        }

    fun dismissStorageNudge() {
        nudgeDismissedAt = System.currentTimeMillis()
        settings.storageNudgeDismissedAt = nudgeDismissedAt
    }

    private val placeIndex = PlaceIndex(application)

    /** Where pictures were taken, by [favoriteKey], and what those places are called; filled in by a background scan. */
    var placeLocations by mutableStateOf<Map<String, LatLon>>(emptyMap())
        private set
    var placeNames by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    private fun scanPlaces(found: List<MediaItem>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (placeLocations.isEmpty()) {
                    placeLocations = placeIndex.locations()
                    placeNames = placeIndex.names()
                }
                if (placeIndex.scan(resolver, found)) {
                    placeLocations = placeIndex.locations()
                    placeNames = placeIndex.names()
                }
            }
        }
    }

    var healthAlerts by mutableStateOf(settings.healthAlerts)
        private set

    fun changeHealthAlerts(on: Boolean) {
        healthAlerts = on
        settings.healthAlerts = on
        HealthAlerts.update(getApplication())
    }

    var appearance by mutableStateOf(settings.appearance)
        private set

    /** Applies and remembers a new look; the whole app redraws with it straight away. */
    fun changeAppearance(new: Appearance) {
        appearance = new.sanitized()
        settings.appearance = appearance
    }

    fun changeAutoBackup(on: Boolean) {
        autoBackup = on
        settings.autoBackup = on
        AutoBackup.update(getApplication())
    }

    private val backupLog = BackupLog(File(application.filesDir, BackupLog.FILE_NAME))

    /** What recent backups did, newest first, for the Backup log in Settings. */
    var logLines by mutableStateOf<List<String>>(emptyList())
        private set

    fun loadLog() {
        viewModelScope.launch { logLines = withContext(Dispatchers.IO) { backupLog.lines() } }
    }

    fun clearLog() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { backupLog.clear() }
            logLines = emptyList()
        }
    }

    fun allowBackUpOnMobileData(allowed: Boolean) {
        backUpOnMobileData = allowed
        settings.backUpOnMobileData = allowed
        AutoBackup.update(getApplication()) // The watch for new pictures depends on which connections are allowed.
    }

    fun allowBrowseOnMobileData(allowed: Boolean) {
        browseOnMobileData = allowed
        settings.browseOnMobileData = allowed
    }

    override fun onCleared() {
        connectivity?.unregisterNetworkCallback(connectionWatcher)
    }

    init {
        connectivity?.registerDefaultNetworkCallback(connectionWatcher)
        loadLog()
        AutoBackup.update(application)
        HealthAlerts.update(application)
        viewModelScope.launch {
            BackupProgress.state.collect { state ->
                val wasBusy = uploadState.isBusy()
                uploadState = state
                if (!state.isBusy()) stopping = false
                // When a backup ends, ask the server again so the grid shows what is now backed up.
                if (wasBusy && !state.isBusy()) {
                    refresh()
                    loadLog()
                }
            }
        }
    }

    private fun UploadState.isBusy() =
        this is UploadState.Running || this is UploadState.Waiting || this is UploadState.PreparingPreviews

    val notBackedUpCount: Int get() = items.size - backedUpIds.size

    fun onMediaAccessChanged(granted: Boolean) {
        hasMediaAccess = granted
        if (granted) refresh()
    }

    /** Reads the phone's library and asks the server which of those items it already has. */
    fun refresh() {
        if (!hasMediaAccess) return
        viewModelScope.launch {
            loadingLibrary = true
            items = withContext(Dispatchers.IO) { MediaLibrary.load(resolver) }
            readPhoneStorage()
            scanPlaces(items)
            loadingLibrary = false
            checkServer()
        }
    }

    fun saveServerAddress(typed: String) {
        val normalized = ServerAddress.normalize(typed)
        if (normalized == null) {
            addressProblem = "That doesn't look like an address. Try something like 192.168.1.20 or http://192.168.1.20:8080."
            return
        }
        addressProblem = null
        if (normalized != serverAddress) settings.authToken = "" // A login is only good for the server that gave it.
        serverAddress = normalized
        settings.serverAddress = normalized
        AutoBackup.update(getApplication())
        HealthAlerts.update(getApplication())
        viewModelScope.launch { checkServer() }
    }

    /** Saves the optional private address; an empty one turns the feature off. */
    fun savePrivateAddress(typed: String) {
        val normalized = if (typed.isBlank()) "" else ServerAddress.normalize(typed)
        if (normalized == null) {
            privateAddressProblem = "That doesn't look like an address. Try something like http://10.8.0.1:8080."
            return
        }
        privateAddressProblem = null
        privateAddress = normalized
        settings.privateAddress = normalized
        ServerRoute.forget()
        viewModelScope.launch { checkServer() }
    }

    private suspend fun checkServer() {
        if (serverAddress.isEmpty()) {
            serverStatus = ServerStatus.NotSet
            return
        }
        serverStatus = ServerStatus.Checking
        withContext(Dispatchers.IO) { ServerRoute.refresh(settings, force = true) }
        activeAddress = ServerRoute.address(settings)
        val client = ServerClient(activeAddress, settings.authToken)
        val toCheck = items
        try {
            val (count, backedUp) = withContext(Dispatchers.IO) {
                val total = client.itemCount()
                val answers = client.lookup(toCheck.map { it.key() })
                total to toCheck.filterIndexed { index, _ -> answers[index] }.map { it.id }.toSet()
            }
            backedUpIds = backedUp
            serverStatus = ServerStatus.Connected(count)
        } catch (error: NotLoggedInException) {
            settings.authToken = ""
            serverStatus = ServerStatus.LoginNeeded
        } catch (error: IOException) {
            serverStatus = ServerStatus.Failed(error.message ?: "The server could not be reached.")
        }
    }

    /** Logs in with the server's password. The password is sent once and not kept; only the login token is. */
    fun logIn(password: String) {
        if (password.isEmpty() || loggingIn) return
        loginProblem = null
        loggingIn = true
        viewModelScope.launch {
            try {
                val token = withContext(Dispatchers.IO) {
                    ServerClient(ServerRoute.address(settings)).logIn(password, Build.MODEL)
                }
                settings.authToken = token
                checkServer()
            } catch (error: IOException) {
                loginProblem = error.message ?: "Could not log in."
            } finally {
                loggingIn = false
            }
        }
    }

    /** Backs up the given items on the phone, or everything not yet on the server when [ids] is null. */
    fun backUp(ids: Set<Long>? = null) {
        if (uploadState.isBusy() || serverStatus !is ServerStatus.Connected || backupMustWaitForWifi) return
        BackupScheduler.start(getApplication(), ids)
    }

    fun stopBackup() {
        stopping = true
        BackupScheduler.stop(getApplication())
    }

    fun dismissResult() {
        BackupProgress.dismiss()
    }
}

private const val CHECK_PAGE_SIZE = 1000
private const val CHECK_PROGRESS_EVERY = 5
