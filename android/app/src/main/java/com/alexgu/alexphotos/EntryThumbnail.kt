package com.alexgu.alexphotos

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where pictures can be fetched from: the phone's own files, and the server. */
class LibraryMedia(
    val phoneItems: Map<Long, MediaItem>,
    val client: ServerClient,
    val resolver: ContentResolver,
    /** False while on mobile data the person has not allowed for browsing: nothing is then fetched from the server. */
    val allowServerDownloads: Boolean = true,
    /** True on mobile data: pictures only on the server open as a small preview until full quality is asked for. */
    val previewsOnly: Boolean = false,
    /** Where the server's previews are kept on this phone, so they do not have to be downloaded every time. */
    val serverPreviews: PreviewDiskCache? = null,
) {
    fun phoneItemFor(entry: LibraryEntry): MediaItem? = entry.localId?.let { phoneItems[it] }

    /** The server's preview picture (a JPEG) for an item: from this phone's cache if it is there, else downloaded and kept. */
    fun serverPreviewBytes(serverId: Long): ByteArray =
        serverPreviews?.get(serverId) ?: client.downloadThumbnail(serverId).also { serverPreviews?.put(serverId, it) }

    /** True for a picture that can only come from the server while that is not allowed right now. */
    fun waitsForWifi(entry: LibraryEntry): Boolean = !allowServerDownloads && phoneItemFor(entry) == null

    /** True for a picture only on the server that should open as a preview first, to save data. */
    fun opensAsPreview(entry: LibraryEntry): Boolean = previewsOnly && phoneItemFor(entry) == null && entry.serverId != null
}

private const val LARGEST_PHONE_PREVIEW_PIXELS = 640
private const val FEWEST_CACHE_BYTES = 32L * 1024 * 1024
private const val MOST_CACHE_BYTES = 160L * 1024 * 1024

/** A preview kept in memory, and how many pixels on a side it was made for (0 for the server's fixed-size previews). */
private class CachedPreview(val bitmap: ImageBitmap, val side: Int)

/**
 * Previews already made, one per picture, so scrolling and pinching do not load them again. Sized to a fifth of what
 * the app may use, which holds a few hundred previews at grid sizes.
 */
private val previewCache = object : LruCache<String, CachedPreview>(
    (Runtime.getRuntime().maxMemory() / 5).coerceIn(FEWEST_CACHE_BYTES, MOST_CACHE_BYTES).toInt(),
) {
    override fun sizeOf(key: String, value: CachedPreview): Int = value.bitmap.width * value.bitmap.height * 4
}

private fun loadPreview(entry: LibraryEntry, media: LibraryMedia, pixels: Int): CachedPreview? {
    val onPhone = media.phoneItemFor(entry)
    if (onPhone != null) {
        try {
            val side = pixels.coerceAtMost(LARGEST_PHONE_PREVIEW_PIXELS)
            return CachedPreview(media.resolver.loadThumbnail(onPhone.uri, Size(side, side), null).asImageBitmap(), side)
        } catch (error: Exception) {
            android.util.Log.w("AlexPhotosPreview", "phone preview failed for ${entry.id}: $error")
            // Fall back to the server's preview below.
        }
    }
    val serverId = entry.serverId
    if (serverId != null && entry.serverHasPreview && media.allowServerDownloads) {
        try {
            val bytes = media.serverPreviewBytes(serverId)
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.let { CachedPreview(it, 0) }
        } catch (_: Exception) {
            return null
        }
    }
    return null
}

/**
 * A square-cropped preview of an entry, from the phone if it is there and from the server if not. A preview already
 * made at this size or bigger is used as it is, and while a bigger one loads the smaller one stays on screen, so
 * zooming never flashes blank squares.
 */
@Composable
fun EntryThumbnail(
    entry: LibraryEntry,
    media: LibraryMedia,
    pixels: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val wanted = if (entry.isOnPhone) pixels.coerceAtMost(LARGEST_PHONE_PREVIEW_PIXELS) else 0
    val preview by produceState<CachedPreview?>(previewCache[entry.id], entry.id, wanted, media.allowServerDownloads) {
        val have = previewCache[entry.id]
        if (have != null) value = have
        if (have != null && have.side >= wanted) return@produceState
        val loaded = withContext(Dispatchers.IO) { loadPreview(entry, media, wanted) }
        if (loaded != null) {
            previewCache.put(entry.id, loaded)
            value = loaded
        }
    }
    val shown = preview?.bitmap
    if (shown != null) {
        Image(shown, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        Box(modifier.background(ios.tilePlaceholder))
    }
}
