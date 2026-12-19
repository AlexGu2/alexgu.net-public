package com.alexgu.alexphotos

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** A picture waiting in Android's trash on this phone; [file] is how Android names it (a Uri). */
data class PhoneTrashed<F : Any>(val key: FileKey, val isVideo: Boolean, val file: F)

/** A picture that is in the trash on the phone, on the server, or both. */
data class TrashedPicture<F : Any>(
    val key: FileKey,
    val isVideo: Boolean,
    /** Where it waits in Android's trash on this phone, if it does. */
    val phoneFile: F?,
    /** Its id on the server, if it waits in the server's trash. */
    val serverId: Long?,
    val serverHasPreview: Boolean,
)

/** Lines up the phone's trash and the server's trash into one list, newest first, one row per picture. */
fun <F : Any> pairTrash(phone: List<PhoneTrashed<F>>, server: List<ServerItem>): List<TrashedPicture<F>> {
    val serverByKey = LinkedHashMap<FileKey, ServerItem>()
    for (item in server) serverByKey.putIfAbsent(item.key(), item)
    val matched = HashSet<FileKey>()
    val rows = ArrayList<TrashedPicture<F>>()
    for (item in phone) {
        val onServer = serverByKey[item.key]
        if (onServer != null) matched += item.key
        rows += TrashedPicture(item.key, item.isVideo, item.file, onServer?.id, onServer?.hasThumbnail ?: false)
    }
    for ((key, item) in serverByKey) {
        if (key !in matched) rows += TrashedPicture<F>(key, item.isVideo, null, item.id, item.hasThumbnail)
    }
    return rows.sortedByDescending { it.key.takenAt }
}

/** Where a trashed picture waits, in words. */
fun TrashedPicture<*>.whereItWaits(): String = when {
    phoneFile != null && serverId != null -> "On this phone and on your server"
    phoneFile != null -> "On this phone"
    else -> "On your server"
}

/**
 * Everything deleted in the last 30 days, from Android's trash on the phone and the server's trash, with a way to
 * bring pictures back. Android asks the person before it restores anything on the phone ([askToRestore]).
 */
@Composable
fun RecentlyDeletedScreen(
    media: LibraryMedia,
    askToRestore: (uris: List<Uri>, onAnswer: (Boolean) -> Unit) -> Unit,
    onChanged: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val pictures by produceState<List<TrashedPicture<Uri>>?>(null, reload) {
        value = withContext(Dispatchers.IO) {
            val onPhone = try {
                MediaLibrary.load(media.resolver, trashedOnly = true).map { PhoneTrashed(it.key(), it.isVideo, it.uri) }
            } catch (_: SecurityException) {
                emptyList()
            }
            val onServer = try {
                problem = null
                media.client.listTrash()
            } catch (error: IOException) {
                problem = "Could not read the server's trash: ${error.message}"
                emptyList()
            }
            pairTrash(onPhone, onServer)
        }
    }

    fun restore(chosen: List<TrashedPicture<Uri>>) {
        if (working || chosen.isEmpty()) return
        working = true
        val restoreOnServer = {
            scope.launch {
                var failed = 0
                withContext(Dispatchers.IO) {
                    for (id in chosen.mapNotNull { it.serverId }) {
                        try {
                            media.client.restoreItem(id)
                        } catch (_: IOException) {
                            failed++
                        }
                    }
                }
                problem = if (failed > 0) "$failed could not be restored on the server. Try again when it is reachable." else null
                working = false
                reload++
                onChanged()
            }
            Unit
        }
        val phoneUris = chosen.mapNotNull { it.phoneFile }
        if (phoneUris.isEmpty()) restoreOnServer() else askToRestore(phoneUris) { allowed ->
            if (allowed) restoreOnServer() else working = false
        }
    }

    Column(Modifier.fillMaxSize().background(ios.groupedBackground).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Recently Deleted", color = ios.label, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Deleted pictures stay here for 30 days, then they are erased.", color = ios.secondaryLabel, fontSize = 14.sp)
            }
            Text(
                "Close",
                color = ios.blue,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onClose).padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
        problem?.let { Text(it, color = ios.red, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
        val shown = pictures
        when {
            shown == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ios.secondaryLabel)
            }
            shown.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Nothing has been deleted lately.", color = ios.secondaryLabel, fontSize = 16.sp)
            }
            else -> {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    items(shown, key = { "${it.key.favoriteKey()}#${it.phoneFile}#${it.serverId}" }) { picture ->
                        TrashRow(picture, media, enabled = !working, onRestore = { restore(listOf(picture)) })
                    }
                }
                OutlinedButton(
                    onClick = { restore(shown) },
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text(if (working) "Restoring…" else "Restore all (${shown.size})") }
            }
        }
    }
}

@Composable
private fun TrashRow(picture: TrashedPicture<Uri>, media: LibraryMedia, enabled: Boolean, onRestore: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val locale = remember { Locale.getDefault() }
    val preview by produceState<ImageBitmap?>(null, picture.phoneFile, picture.serverId) {
        value = withContext(Dispatchers.IO) {
            try {
                val onPhone = picture.phoneFile
                val serverId = picture.serverId
                when {
                    onPhone != null -> media.resolver.loadThumbnail(onPhone, Size(160, 160), null).asImageBitmap()
                    serverId != null && picture.serverHasPreview -> {
                        val bytes = media.client.downloadThumbnail(serverId)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                    else -> null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().background(ios.card).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(ios.tilePlaceholder)) {
            preview?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f)) {
            Text(picture.key.name, color = ios.label, fontSize = 16.sp, maxLines = 1)
            Text(
                dayLabel(Instant.ofEpochMilli(picture.key.takenAt).atZone(zone).toLocalDate(), java.time.LocalDate.now(zone), locale) +
                    if (picture.isVideo) "  ·  Video" else "",
                color = ios.secondaryLabel,
                fontSize = 13.sp,
            )
            Text(picture.whereItWaits(), color = ios.secondaryLabel, fontSize = 13.sp)
        }
        Text(
            "Restore",
            color = if (enabled) ios.blue else ios.secondaryLabel,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(enabled = enabled, onClick = onRestore).padding(8.dp),
        )
    }
}
