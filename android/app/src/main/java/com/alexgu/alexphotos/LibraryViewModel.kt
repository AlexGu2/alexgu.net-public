package com.alexgu.alexphotos

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.ZoneId
import java.util.Locale

/** What the Library screen shows and what the person has done to it: zoom level, selection, the open picture. */
class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = AppSettings(application)
    private var local: List<LocalFile> = emptyList()
    private var server: List<ServerItem> = emptyList()

    /** Everything on the phone and on the server, newest first. */
    var entries by mutableStateOf<List<LibraryEntry>>(emptyList())
        private set
    var serverProblem by mutableStateOf<String?>(null)
        private set
    var loadingServer by mutableStateOf(false)
        private set

    private var allEntries: List<LibraryEntry> = emptyList()

    /** Every folder with its pictures, the one with the newest picture first. */
    var albums by mutableStateOf<List<Album>>(emptyList())
        private set

    /** The folder being looked at, or null when the whole library (or the list of folders) is shown. */
    var openAlbum by mutableStateOf<Album?>(null)
        private set

    /** What the search box and the heart button in the Library are set to. */
    var filter by mutableStateOf(LibraryFilter())
        private set
    private val zone = ZoneId.systemDefault()
    private val locale = Locale.getDefault()

    private fun visible(base: List<LibraryEntry>) = filterEntries(base, filter, favorites, zone, locale)

    private fun refilter() {
        entries = visible(openAlbum?.entries ?: allEntries)
        val stillThere = entries.mapTo(HashSet()) { it.id }
        selectedIds = selectedIds.filterTo(HashSet()) { it in stillThere }
    }

    fun changeSearch(text: String) {
        filter = filter.copy(query = text)
        refilter()
    }

    fun toggleFavoritesOnly() {
        filter = filter.copy(favoritesOnly = !filter.favoritesOnly)
        refilter()
    }

    var zoom by mutableStateOf(LibraryZoom.ALL)
    var columns by mutableIntStateOf(3)

    var selecting by mutableStateOf(false)
        private set
    var selectedIds by mutableStateOf<Set<String>>(emptySet())
        private set

    /** The id of the picture open full screen, or null. */
    var viewingId by mutableStateOf<String?>(null)
        private set

    /** The picture open in the editor, or null. */
    var editing by mutableStateOf<LibraryEntry?>(null)
        private set

    /** Set when a Years or Months tile is tapped: the grid it opens scrolls to this picture. */
    var jumpToId by mutableStateOf<String?>(null)
        private set

    var favorites by mutableStateOf(settings.favorites)
        private set

    private var locked = settings.lockedPictures
    private var placeLocations: Map<String, LatLon> = emptyMap()
    private var placeNames: Map<String, String> = emptyMap()

    /** Called when the background scan has found where more pictures were taken. */
    fun setPlaces(locations: Map<String, LatLon>, names: Map<String, String>) {
        placeLocations = locations
        placeNames = names
        rebuild()
    }

    /** Hides the chosen pictures from the Library; they appear only in the Locked album. */
    fun lockPictures(entries: List<LibraryEntry>) {
        locked = locked.lock(entries.map { it.key.favoriteKey() })
        settings.lockedPictures = locked
        pushOrganization()
        stopSelecting()
        rebuild()
    }

    /** Takes the chosen pictures out of the Locked album and back into the Library. */
    fun unlockPictures(entries: List<LibraryEntry>) {
        locked = locked.unlock(entries.map { it.key.favoriteKey() })
        settings.lockedPictures = locked
        pushOrganization()
        stopSelecting()
        rebuild()
    }

    /** Leaves the Locked album, for when the app is put away, so it asks for the screen lock again next time. */
    fun lockAgain() {
        if (openAlbum?.let(LockedPictures::isLockedAlbum) == true) leaveAlbum()
    }

    /** The albums made by hand; they are listed before the phone's folders on the Albums screen. */
    private var customAlbums = settings.customAlbums

    fun addToAlbum(name: String, entries: List<LibraryEntry>) {
        customAlbums = customAlbums.add(name, entries.map { it.key.favoriteKey() })
        settings.customAlbums = customAlbums
        pushOrganization()
        rebuild()
    }

    /** Takes the chosen pictures out of the album that is open (they stay in the library). */
    fun removeFromOpenAlbum(entries: List<LibraryEntry>) {
        val album = openAlbum?.takeIf { CustomAlbums.isCustom(it) } ?: return
        customAlbums = customAlbums.remove(album.name, entries.map { it.key.favoriteKey() })
        settings.customAlbums = customAlbums
        pushOrganization()
        stopSelecting()
        rebuild()
    }

    /** Deletes the open album itself; its pictures stay in the library. */
    fun deleteOpenAlbum() {
        val album = openAlbum?.takeIf { CustomAlbums.isCustom(it) } ?: return
        customAlbums = customAlbums.delete(album.name)
        settings.customAlbums = customAlbums
        pushOrganization()
        leaveAlbum()
        rebuild()
    }

    /** The names of the albums made by hand, for the "Add to Album" list. */
    val customAlbumNames: List<String> get() = customAlbums.albums.keys.sorted()

    init {
        viewModelScope.launch {
            var wasBusy = false
            BackupProgress.state.collect { state ->
                val busy = state is UploadState.Running || state is UploadState.Waiting || state is UploadState.PreparingPreviews
                // When a backup ends, ask the server again so newly backed-up pictures show their cloud.
                if (wasBusy && !busy) reloadServer()
                wasBusy = busy
            }
        }
    }

    /** Called whenever the list of pictures on the phone changes. */
    fun setLocal(files: List<LocalFile>) {
        local = files
        rebuild()
    }

    /** Asks the server for everything it holds, so the library can show what is backed up. */
    fun reloadServer() {
        if (loadingServer) return
        val address = settings.serverAddress
        if (address.isEmpty()) {
            server = emptyList()
            rebuild()
            return
        }
        loadingServer = true
        viewModelScope.launch {
            try {
                val client = ServerClient(ServerRoute.address(settings), settings.authToken)
                server = withContext(Dispatchers.IO) { loadEverything(client) }
                serverProblem = null
                syncOrganization(client)
            } catch (error: NotLoggedInException) {
                serverProblem = "Log in in Settings (the gear) to see what is backed up."
            } catch (error: IOException) {
                serverProblem = error.message ?: "Could not load what is backed up."
            } finally {
                loadingServer = false
                rebuild()
            }
        }
    }

    /** The albums and Locked list as they are on this phone. */
    private fun organizationOnPhone() = Organization(customAlbums, locked)

    /**
     * Makes the phone and the server agree on the albums and Locked list, so the website shows the same ones. A problem
     * here never hides the library; the next reload tries again.
     */
    private suspend fun syncOrganization(client: ServerClient) {
        try {
            val onPhone = organizationOnPhone()
            val decision = withContext(Dispatchers.IO) {
                decideSync(onPhone, settings.organizationPending, client.organization()).also { decision ->
                    if (decision is SyncDecision.SendPhoneCopy) {
                        client.saveOrganization(onPhone)
                        settings.organizationPending = false
                    }
                }
            }
            // Only take the server's copy if nothing was changed on the phone while the server was being asked.
            if (decision is SyncDecision.UseServerCopy && organizationOnPhone() == onPhone) {
                customAlbums = decision.organization.albums
                locked = decision.organization.locked
                settings.customAlbums = customAlbums
                settings.lockedPictures = locked
            }
        } catch (error: IOException) {
            // Kept for the next reload: the change stays marked as waiting if it was one.
        }
    }

    /** Sends the albums and Locked list to the server after a change. If that fails, the change is sent on the next reload. */
    private fun pushOrganization() {
        settings.organizationPending = true
        if (settings.serverAddress.isEmpty()) return
        val sent = organizationOnPhone()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ServerClient(ServerRoute.address(settings), settings.authToken).saveOrganization(sent)
                }
                if (organizationOnPhone() == sent) settings.organizationPending = false
            } catch (error: IOException) {
                // Still marked as waiting; the next reload sends it.
            }
        }
    }

    private fun loadEverything(client: ServerClient): List<ServerItem> {
        val everything = mutableListOf<ServerItem>()
        while (true) {
            val page = client.listItems(PAGE_SIZE, everything.size)
            everything += page.items
            if (page.items.isEmpty() || everything.size >= page.total) return everything
        }
    }

    private fun rebuild() {
        val merged = mergeLibrary(local, server)
        allEntries = locked.visible(merged)
        albums = customAlbums.asAlbums(allEntries) + groupByAlbum(allEntries) +
            Places.albums(allEntries, placeLocations, placeNames) + listOfNotNull(locked.album(merged))
        val wasOpen = openAlbum
        openAlbum = wasOpen?.let { shown -> albums.firstOrNull { it.folder == shown.folder } }
        if (wasOpen != null && openAlbum == null) zoom = LibraryZoom.ALBUMS
        refilter()
    }

    fun showAlbum(album: Album) {
        stopSelecting()
        openAlbum = album
        entries = visible(album.entries)
        zoom = LibraryZoom.ALL
    }

    /** Back from one folder to the list of folders. */
    fun leaveAlbum() {
        stopSelecting()
        openAlbum = null
        entries = visible(allEntries)
        zoom = LibraryZoom.ALBUMS
    }

    fun startSelecting() {
        selecting = true
        selectedIds = emptySet()
    }

    fun stopSelecting() {
        selecting = false
        selectedIds = emptySet()
    }

    fun toggleSelected(entry: LibraryEntry) {
        selectedIds = if (entry.id in selectedIds) selectedIds - entry.id else selectedIds + entry.id
    }

    fun open(entry: LibraryEntry) {
        viewingId = entry.id
    }

    fun closeViewer() {
        viewingId = null
        // A picture un-hearted while looking at it leaves the Favorites view only now, so the viewer never shifts under the person.
        if (filter.favoritesOnly) refilter()
    }

    fun edit(entry: LibraryEntry) {
        editing = entry
    }

    fun closeEditor() {
        editing = null
    }

    /** Opens a more detailed view (for example Months from a year) scrolled to the picture that was tapped. */
    fun zoomInto(entry: LibraryEntry, level: LibraryZoom) {
        jumpToId = entry.id
        zoom = level
    }

    fun jumpHandled() {
        jumpToId = null
    }

    /** The Clean up in progress, or null. */
    var cleanUp by mutableStateOf<CleanUpSession?>(null)
        private set

    /** True on the final screen of a Clean up, where the marked pictures are listed and deleting is confirmed. */
    var reviewingCleanUp by mutableStateOf(false)
        private set

    /** True from the moment deleting is confirmed until it has finished. */
    var deleting by mutableStateOf(false)
        private set

    fun startCleanUp() {
        cleanUp = CleanUpSession.start(entries, settings.keptInCleanUp)
        reviewingCleanUp = false
    }

    fun swipeToTrash() {
        cleanUp = cleanUp?.trash()
    }

    fun swipeToKeep() {
        cleanUp = cleanUp?.keep()
    }

    fun undoSwipe() {
        cleanUp = cleanUp?.undo()
    }

    fun unmarkForTrash(entry: LibraryEntry) {
        cleanUp = cleanUp?.unmark(entry)
    }

    /** Done was tapped: if anything is marked, show the final question; otherwise just leave. */
    fun finishSwiping() {
        val session = cleanUp ?: return
        if (session.markedForTrash.isEmpty()) leaveCleanUp() else reviewingCleanUp = true
    }

    fun backToSwiping() {
        reviewingCleanUp = false
    }

    /** Leaves Clean up without deleting anything, remembering which pictures were kept. */
    fun leaveCleanUp() {
        cleanUp?.let { settings.keptInCleanUp = settings.keptInCleanUp + it.kept.map { entry -> entry.key.favoriteKey() } }
        cleanUp = null
        reviewingCleanUp = false
        deleting = false
    }

    /** Starts over, showing the pictures that were kept before as well. */
    fun showKeptPicturesAgain() {
        settings.keptInCleanUp = emptySet()
        startCleanUp()
    }

    fun beginDeleting() {
        deleting = true
    }

    fun cancelDeleting() {
        deleting = false
    }

    /**
     * Moves the server's copies of [entries] to its trash, then reports how many could not be moved. Pictures that are
     * not on the server are skipped. If the server cannot be reached, everything still to do counts as not moved.
     */
    fun deleteFromServer(entries: List<LibraryEntry>, onFinished: (failed: Int) -> Unit) {
        val address = settings.serverAddress
        val serverIds = entries.mapNotNull { it.serverId }
        if (address.isEmpty() || serverIds.isEmpty()) {
            onFinished(0)
            return
        }
        deleting = true
        viewModelScope.launch {
            val client = ServerClient(ServerRoute.address(settings), settings.authToken)
            val failed = withContext(Dispatchers.IO) {
                var failures = 0
                for ((index, id) in serverIds.withIndex()) {
                    try {
                        client.deleteItem(id)
                    } catch (_: ConnectionLostException) {
                        failures += serverIds.size - index
                        break
                    } catch (_: IOException) {
                        failures++
                    }
                }
                failures
            }
            deleting = false
            onFinished(failed)
        }
    }

    fun isFavorite(entry: LibraryEntry) = entry.key.favoriteKey() in favorites

    fun toggleFavorite(entry: LibraryEntry) {
        val key = entry.key.favoriteKey()
        favorites = if (key in favorites) favorites - key else favorites + key
        settings.favorites = favorites
    }

    private companion object {
        const val PAGE_SIZE = 1000
    }
}

/** How a picture is remembered as a favourite: the same name, size and date the rest of the app matches on. */
fun FileKey.favoriteKey(): String = "$name\t$size\t$takenAt"
