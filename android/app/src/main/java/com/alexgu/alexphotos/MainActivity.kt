package com.alexgu.alexphotos

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val backupModel: BackupViewModel by viewModels()
    private val libraryModel: LibraryViewModel by viewModels()

    override fun onStop() {
        super.onStop()
        libraryModel.lockAgain()
    }

    /** The one picture another app (such as the camera) asked to open, shown instead of the library until dismissed. */
    private var openedPicture by mutableStateOf<OpenedPicture?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) showPictureOpenedByAnotherApp(intent)
        setContent {
            IosTheme(backupModel.appearance) {
                val opened = openedPicture
                if (opened != null) {
                    SinglePictureScreen(opened, onOpenLibrary = { openedPicture = null })
                } else {
                    AlexPhotosApp(backupModel, libraryModel, permissionsToRequest(), onShare = ::share)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showPictureOpenedByAnotherApp(intent)
    }

    /** If [intent] is another app asking to view a picture, works out whether it may be shown and shows it. */
    private fun showPictureOpenedByAnotherApp(intent: Intent) {
        val uri = intent.data
        if (intent.action != Intent.ACTION_VIEW || uri == null) return
        if (!canOpenInViewer(intent.type ?: contentResolver.getType(uri))) return
        lifecycleScope.launch {
            val key = withContext(Dispatchers.IO) { keyOfPictureInLibrary(uri) }
            openedPicture = OpenedPicture(uri, decideOpenedPicture(key, AppSettings(this@MainActivity).lockedPictures))
        }
    }

    /** The name, size and date of [uri] if it is a picture in the phone's library, so Locked can be checked; else null. */
    private fun keyOfPictureInLibrary(uri: Uri): FileKey? {
        if (uri.authority != MediaStore.AUTHORITY) return null
        return try {
            MediaLibrary.load(contentResolver, onlyId = ContentUris.parseId(uri)).firstOrNull()?.key()
        } catch (error: NumberFormatException) {
            null
        } catch (error: SecurityException) {
            null
        }
    }

    override fun onResume() {
        super.onResume()
        backupModel.onMediaAccessChanged(hasMediaAccess())
    }

    /** Opens Android's share sheet for pictures that are on this phone. */
    private fun share(items: List<MediaItem>) {
        if (items.isEmpty()) return
        val intent = if (items.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items[0].mimeType
                putExtra(Intent.EXTRA_STREAM, items[0].uri)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items.map { it.uri }))
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(intent, null))
    }

    private fun permissionsToRequest(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
    }

    private fun isGranted(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun hasMediaAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            isGranted(Manifest.permission.READ_MEDIA_IMAGES) ||
                isGranted(Manifest.permission.READ_MEDIA_VIDEO) ||
                isGranted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            isGranted(Manifest.permission.READ_MEDIA_IMAGES) || isGranted(Manifest.permission.READ_MEDIA_VIDEO)
        else -> isGranted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

@Composable
private fun AlexPhotosApp(
    backup: BackupViewModel,
    library: LibraryViewModel,
    permissions: Array<String>,
    onShare: (List<MediaItem>) -> Unit,
) {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    val askForAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val mediaPermissions = permissions.filter {
            it != Manifest.permission.ACCESS_MEDIA_LOCATION && it != Manifest.permission.POST_NOTIFICATIONS
        }
        backup.onMediaAccessChanged(mediaPermissions.any { result[it] == true })
    }

    var idsToBackUp by remember { mutableStateOf<Set<Long>?>(null) }
    val askForNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Backing up works either way; the notification is only a convenience.
        backup.backUp(idsToBackUp)
    }
    val startBackup = { ids: Set<Long>? ->
        if (backup.backupMustWaitForWifi) {
            Toast.makeText(context, WAIT_FOR_WIFI_BACKUP_MESSAGE, Toast.LENGTH_LONG).show()
        } else {
            idsToBackUp = ids
            val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            if (needsNotificationPermission) askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) else backup.backUp(ids)
        }
    }

    // Deleting from Clean up: the phone's copies go to Android's trash (which asks the person first), then the server's.
    var pendingTrash by remember { mutableStateOf<List<LibraryEntry>>(emptyList()) }
    val finishDeleting = { entries: List<LibraryEntry> ->
        library.deleteFromServer(entries) { failed ->
            val message = if (failed == 0) {
                "Moved ${entries.size} to the trash."
            } else {
                "Moved ${entries.size} to the trash, but $failed could not be deleted on the server. Try again when it is reachable."
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            library.leaveCleanUp()
            backup.refresh()
            library.reloadServer()
        }
    }
    val askToTrash = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            finishDeleting(pendingTrash)
        } else {
            library.cancelDeleting()
            Toast.makeText(context, "Nothing was deleted.", Toast.LENGTH_LONG).show()
        }
    }

    // Free up space (Settings): the phone copies the Backup check verified go to Android's trash, which asks the person first.
    val askToFreeUp = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val freed = result.resultCode == Activity.RESULT_OK
        Toast.makeText(
            context,
            if (freed) "Moved to the trash on this phone. They stay there for 30 days." else "Nothing was removed.",
            Toast.LENGTH_LONG,
        ).show()
        if (freed) {
            backup.clearCheck()
            backup.clearDuplicates()
            backup.refresh()
        }
    }

    // Recently Deleted: bringing pictures back out of Android's trash also needs the person's approval.
    var showRecentlyDeleted by rememberSaveable { mutableStateOf(false) }
    var restoreAnswer by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val askToRestore = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        restoreAnswer?.invoke(result.resultCode == Activity.RESULT_OK)
        restoreAnswer = null
    }

    // The library is rebuilt whenever the phone's pictures change, and refreshed from the server once it is reachable.
    // The grid opens (and changes at once when the setting does) with the number of columns chosen in Settings.
    LaunchedEffect(backup.appearance.gridColumns) { library.columns = backup.appearance.gridColumns }
    LaunchedEffect(backup.placeLocations, backup.placeNames) { library.setPlaces(backup.placeLocations, backup.placeNames) }
    LaunchedEffect(backup.items) { library.setLocal(backup.items.map { LocalFile(it.id, it.key(), it.isVideo, it.folder) }) }
    LaunchedEffect(backup.serverStatus) {
        if (backup.serverStatus is ServerStatus.Connected || backup.serverStatus == ServerStatus.NotSet) library.reloadServer()
    }
    // One folder of kept previews per server, so a different server's pictures are never mixed up with these.
    val serverPreviews = remember(backup.serverAddress) {
        PreviewDiskCache(File(context.cacheDir, "server-previews/${backup.serverAddress.hashCode()}"))
    }
    val allowServerDownloads = !backup.browsingMustWaitForWifi
    val media = remember(backup.items, backup.activeAddress, backup.serverStatus, allowServerDownloads, backup.onMobileData) {
        LibraryMedia(
            phoneItems = backup.items.associateBy { it.id },
            client = ServerClient(backup.activeAddress, AppSettings(context).authToken),
            resolver = context.contentResolver,
            allowServerDownloads = allowServerDownloads,
            previewsOnly = backup.onMobileData,
            serverPreviews = serverPreviews,
        )
    }
    val connected = backup.serverStatus is ServerStatus.Connected
    val backupBusy = backup.uploadState is UploadState.Running || backup.uploadState is UploadState.Waiting ||
        backup.uploadState is UploadState.PreparingPreviews

    // Delete locally / Delete on server from the selection bar. Each asks first when it should, and the server's copies stay
    // untouched by "locally" (and the phone's by "on server").
    var confirmingLocalDelete by remember { mutableStateOf<List<LibraryEntry>?>(null) }
    var confirmingServerDelete by remember { mutableStateOf<List<LibraryEntry>?>(null) }
    val askToTrashLocally = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val trashed = result.resultCode == Activity.RESULT_OK
        Toast.makeText(context, if (trashed) "Moved to the trash on this phone." else "Nothing was deleted.", Toast.LENGTH_LONG).show()
        if (trashed) {
            library.stopSelecting()
            backup.refresh()
        }
    }
    val deleteLocally = { entries: List<LibraryEntry> ->
        val pictures = entries.mapNotNull { media.phoneItemFor(it)?.uri }
        if (pictures.isNotEmpty()) {
            val request = MediaStore.createTrashRequest(context.contentResolver, pictures, true)
            askToTrashLocally.launch(IntentSenderRequest.Builder(request).build())
        }
    }
    var openingLocked by remember { mutableStateOf<Album?>(null) }
    val askForScreenLock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val album = openingLocked
        openingLocked = null
        if (result.resultCode == Activity.RESULT_OK && album != null) library.showAlbum(album)
    }
    var choosingAlbumFor by remember { mutableStateOf<List<LibraryEntry>?>(null) }
    var confirmingAlbumDelete by remember { mutableStateOf(false) }
    val saveScope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val saveSeveralToPhone = { entries: List<LibraryEntry> ->
        if (!saving && entries.isNotEmpty()) {
            saving = true
            library.stopSelecting()
            saveScope.launch {
                var saved = 0
                for ((index, entry) in entries.withIndex()) {
                    Toast.makeText(context, "Saving ${index + 1} of ${entries.size}…", Toast.LENGTH_SHORT).show()
                    val serverId = entry.serverId ?: continue
                    try {
                        withContext(Dispatchers.IO) {
                            SaveToPhone.save(context.contentResolver, entry.key.name, entry.isVideo, entry.takenAt) { out ->
                                media.client.downloadOriginalTo(serverId, out)
                            }
                        }
                        saved++
                    } catch (_: IOException) {
                        // Counted below; the next picture may still work.
                    }
                }
                saving = false
                Toast.makeText(context, SelectionSave.summary(saved, entries.size - saved), Toast.LENGTH_LONG).show()
                backup.refresh()
            }
        }
    }
    val deleteOnServer = { entries: List<LibraryEntry> ->
        library.deleteFromServer(entries) { failed ->
            val message = if (failed == 0) "Deleted on the server." else "$failed could not be deleted on the server. Try again when it is reachable."
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            library.stopSelecting()
            backup.refresh()
            library.reloadServer()
        }
    }

    Box(Modifier.fillMaxSize().background(ios.background)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                LibraryScreen(
                    library = library,
                    backup = backup,
                    media = media,
                    onRequestAccess = { askForAccess.launch(permissions) },
                    onOpenSettings = { showSettings = true },
                    onDeleteAlbum = { confirmingAlbumDelete = true },
                    onOpenLocked = { album ->
                        val keyguard = context.getSystemService(KeyguardManager::class.java)
                        val confirm = keyguard.createConfirmDeviceCredentialIntent("Locked pictures", "Confirm it's you to see them.")
                        if (!keyguard.isDeviceSecure || confirm == null) {
                            Toast.makeText(context, NEEDS_SCREEN_LOCK_MESSAGE, Toast.LENGTH_LONG).show()
                        } else {
                            openingLocked = album
                            askForScreenLock.launch(confirm)
                        }
                    },
                )
            }
            if (library.selecting) {
                val chosen = library.entries.filter { it.id in library.selectedIds }
                SelectionToolbar(
                    chosen = chosen,
                    canBackUp = connected && !backupBusy,
                    onShare = { onShare(chosen.mapNotNull { media.phoneItemFor(it) }) },
                    onBackUp = {
                        startBackup(chosen.filter { it.isOnPhone && !it.isBackedUp }.mapNotNull { it.localId }.toSet())
                        library.stopSelecting()
                    },
                    onDeleteLocally = {
                        if (SelectionDelete.needsLocalConfirmation(chosen)) confirmingLocalDelete = chosen else deleteLocally(chosen)
                    },
                    onDeleteOnServer = { confirmingServerDelete = chosen },
                    onSaveToPhone = { saveSeveralToPhone(SelectionSave.saveable(chosen)) },
                    onAddToAlbum = { choosingAlbumFor = chosen },
                    lockLabel = if (library.openAlbum?.let(LockedPictures::isLockedAlbum) == true) "Remove from Locked" else "Hide in Locked",
                    onLock = {
                        if (library.openAlbum?.let(LockedPictures::isLockedAlbum) == true) {
                            library.unlockPictures(chosen)
                        } else if (screenLockIsSet(context)) {
                            library.lockPictures(chosen)
                            Toast.makeText(context, "Hidden. Find them in Albums > Locked.", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, NEEDS_SCREEN_LOCK_MESSAGE, Toast.LENGTH_LONG).show()
                        }
                    },
                    onRemoveFromAlbum = if (library.openAlbum?.let(CustomAlbums::isCustom) == true) {
                        { library.removeFromOpenAlbum(chosen) }
                    } else {
                        null
                    },
                )
            } else {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
        choosingAlbumFor?.let { entries ->
            AddToAlbumDialog(
                existing = library.customAlbumNames,
                onChosen = { name ->
                    library.addToAlbum(name, entries)
                    library.stopSelecting()
                    choosingAlbumFor = null
                    Toast.makeText(context, "Added to ${CustomAlbums.cleanName(name)}.", Toast.LENGTH_SHORT).show()
                },
                onCancel = { choosingAlbumFor = null },
            )
        }
        if (confirmingAlbumDelete) {
            AlertDialog(
                onDismissRequest = { confirmingAlbumDelete = false },
                title = { Text("Delete this album?") },
                text = { Text("Only the album goes. Its pictures stay in your library.") },
                confirmButton = {
                    TextButton(onClick = { confirmingAlbumDelete = false; library.deleteOpenAlbum() }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { confirmingAlbumDelete = false }) { Text("Cancel") } },
            )
        }
        confirmingLocalDelete?.let { entries ->
            val notBackedUp = entries.count { it.isOnPhone && !it.isBackedUp }
            AlertDialog(
                onDismissRequest = { confirmingLocalDelete = null },
                title = { Text("Delete from this phone?") },
                text = { Text("${if (notBackedUp == 1) "1 chosen picture is" else "$notBackedUp chosen pictures are"} not backed up. Deleting ${if (notBackedUp == 1) "it" else "them"} here means ${if (notBackedUp == 1) "it" else "they"} will not be anywhere else.") },
                confirmButton = {
                    TextButton(onClick = { confirmingLocalDelete = null; deleteLocally(entries) }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { confirmingLocalDelete = null }) { Text("Cancel") } },
            )
        }
        confirmingServerDelete?.let { entries ->
            val onServer = entries.filter { it.isBackedUp }
            AlertDialog(
                onDismissRequest = { confirmingServerDelete = null },
                title = { Text("Delete on the server?") },
                text = { Text("This deletes ${onServer.size} backed-up ${if (onServer.size == 1) "picture" else "pictures"} from the server. Copies on this phone stay.") },
                confirmButton = {
                    TextButton(onClick = { confirmingServerDelete = null; deleteOnServer(onServer) }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { confirmingServerDelete = null }) { Text("Cancel") } },
            )
        }
        if (showSettings) {
            SettingsScreen(
                viewModel = backup,
                onClose = { showSettings = false },
                onRequestAccess = { askForAccess.launch(permissions) },
                onBackUp = { startBackup(null) },
                onOpenRecentlyDeleted = { showRecentlyDeleted = true },
                onFreeUp = { verified ->
                    val request = MediaStore.createTrashRequest(context.contentResolver, verified.map { it.uri }, true)
                    askToFreeUp.launch(IntentSenderRequest.Builder(request).build())
                },
            )
        }
        if (showRecentlyDeleted) {
            RecentlyDeletedScreen(
                media = media,
                askToRestore = { pictures, onAnswer ->
                    restoreAnswer = onAnswer
                    val request = MediaStore.createTrashRequest(context.contentResolver, pictures, false)
                    askToRestore.launch(IntentSenderRequest.Builder(request).build())
                },
                onChanged = {
                    backup.refresh()
                    library.reloadServer()
                },
                onClose = { showRecentlyDeleted = false },
            )
        }
        if (library.cleanUp != null) {
            CleanUpScreen(
                library = library,
                media = media,
                onDelete = { entries ->
                    library.beginDeleting()
                    pendingTrash = entries
                    val pictures = entries.mapNotNull { media.phoneItemFor(it)?.uri }
                    if (pictures.isEmpty()) {
                        finishDeleting(entries)
                    } else {
                        // Android asks the person to approve moving these to its trash, then answers in askToTrash.
                        val request = MediaStore.createTrashRequest(context.contentResolver, pictures, true)
                        askToTrash.launch(IntentSenderRequest.Builder(request).build())
                    }
                },
            )
        }
        if (library.viewingId != null) ViewerScreen(library, media, onShare, onSavedToPhone = backup::refresh)
        library.editing?.let { entry ->
            EditorScreen(
                entry = entry,
                media = media,
                onCancel = library::closeEditor,
                onSaved = { uri ->
                    val backingUp = connected && !backupBusy && !backup.backupMustWaitForWifi
                    library.closeEditor()
                    library.closeViewer()
                    backup.refresh()
                    // The edited copy is a new picture on the phone; back it up like any other when the server is ready.
                    if (backingUp) backup.backUp(setOf(ContentUris.parseId(uri)))
                    Toast.makeText(context, if (backingUp) "Saved a copy. Backing it up…" else "Saved a copy.", Toast.LENGTH_LONG).show()
                },
            )
        }
    }
}

private const val NEEDS_SCREEN_LOCK_MESSAGE =
    "Set a screen lock (PIN, pattern or fingerprint) in your phone's settings first. The Locked album uses it."

private fun screenLockIsSet(context: android.content.Context): Boolean =
    context.getSystemService(KeyguardManager::class.java).isDeviceSecure
