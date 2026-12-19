package com.alexgu.alexphotos

import android.graphics.BitmapFactory
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.io.IOException
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

private const val MAX_ZOOM = 6f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val SWIPE_DOWN_TO_CLOSE_PIXELS = 220f
private const val FULL_PHOTO_MAX_SIDE_PIXELS = 2048

/** Whether the viewer offers to copy a picture that is only on the server back onto the phone. */
private enum class SaveState { NotNeeded, Ready, Saving }

/**
 * A picture or video open full screen, like in the iPhone's Photos app: swipe sideways for the next one, pinch or
 * double-tap to zoom, tap to hide the bars, swipe down to close.
 */
@Composable
fun ViewerScreen(library: LibraryViewModel, media: LibraryMedia, onShare: (List<MediaItem>) -> Unit, onSavedToPhone: () -> Unit) {
    val entries = library.entries
    if (entries.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    val start = entries.indexOfFirst { it.id == library.viewingId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { entries.size }
    var barsShown by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var infoOpen by remember { mutableStateOf(false) }
    val current = entries.getOrNull(pager.currentPage)
    LaunchedEffect(pager.currentPage) { zoomed = false }
    LaunchedEffect(playing, pager.currentPage) {
        if (!playing) return@LaunchedEffect
        delay(Slideshow.SECONDS_PER_PICTURE * 1000)
        val next = Slideshow.nextPage(pager.currentPage, entries.map { it.isVideo })
        if (next == null) playing = false else pager.animateScrollToPage(next)
    }
    BackHandler { if (infoOpen) infoOpen = false else library.closeViewer() }

    val darkBackground = !barsShown || current?.isVideo == true
    val background by animateColorAsState(if (darkBackground) Color.Black else ios.background, label = "viewer background")
    Box(Modifier.fillMaxSize().background(background)) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !zoomed,
            pageSpacing = 12.dp,
            key = { entries.getOrNull(it)?.id ?: it },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val entry = entries[page]
            if (entry.isVideo) {
                VideoPage(entry, media)
            } else {
                PhotoPage(
                    entry = entry,
                    media = media,
                    onZoomChanged = { zoomed = it },
                    onToggleBars = {
                        // Touching a picture during a slideshow stops it and brings the bars back.
                        if (playing) {
                            playing = false
                            barsShown = true
                        } else {
                            barsShown = !barsShown
                        }
                    },
                    onClose = library::closeViewer,
                )
            }
        }

        if (current != null) {
            AnimatedVisibility(barsShown, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                ViewerTopBar(current, onBack = library::closeViewer, onEdit = if (current.isVideo) null else ({ library.edit(current) }))
            }
            AnimatedVisibility(barsShown, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                ViewerToolbar(
                    canShare = current.isOnPhone,
                    playing = playing,
                    onTogglePlaying = {
                        playing = !playing
                        barsShown = !playing
                    },
                    saveState = when {
                        current.isOnPhone || current.serverId == null -> SaveState.NotNeeded
                        saving -> SaveState.Saving
                        else -> SaveState.Ready
                    },
                    onSave = {
                        val serverId = current.serverId
                        if (serverId != null) {
                            saving = true
                            Toast.makeText(context, "Saving to your phone…", Toast.LENGTH_SHORT).show()
                            scope.launch {
                                val problem = try {
                                    withContext(Dispatchers.IO) {
                                        SaveToPhone.save(context.contentResolver, current.key.name, current.isVideo, current.takenAt) { out ->
                                            media.client.downloadOriginalTo(serverId, out)
                                        }
                                    }
                                    null
                                } catch (error: IOException) {
                                    error.message ?: "The picture could not be saved."
                                }
                                saving = false
                                Toast.makeText(context, problem ?: "Saved to your phone's gallery.", Toast.LENGTH_LONG).show()
                                if (problem == null) onSavedToPhone()
                            }
                        }
                    },
                    favorite = library.isFavorite(current),
                    onShare = { media.phoneItemFor(current)?.let { onShare(listOf(it)) } },
                    onFavorite = { library.toggleFavorite(current) },
                    onInfo = { infoOpen = true },
                )
            }
            if (infoOpen) InfoPanel(current, onClose = { infoOpen = false })
        }
    }
}

@Composable
private fun ViewerTopBar(entry: LibraryEntry, onBack: () -> Unit, onEdit: (() -> Unit)?) {
    val zone = remember { ZoneId.systemDefault() }
    val locale = remember { Locale.getDefault() }
    val date = Instant.ofEpochMilli(entry.takenAt).atZone(zone).toLocalDate()
    Box(Modifier.fillMaxWidth().background(ios.bar).statusBarsPadding().height(56.dp)) {
        Box(Modifier.align(Alignment.CenterStart).clickable(onClick = onBack).padding(horizontal = 12.dp, vertical = 12.dp)) {
            ChevronLeftIcon(ios.blue, 26.dp)
        }
        if (onEdit != null) {
            Text(
                "Edit",
                color = ios.blue,
                fontSize = 17.sp,
                modifier = Modifier.align(Alignment.CenterEnd).clickable(onClick = onEdit).padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(dayLabel(date, LocalDate.now(zone), locale), color = ios.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(timeLabel(entry.takenAt, zone, locale), color = ios.secondaryLabel, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ViewerToolbar(
    canShare: Boolean,
    playing: Boolean,
    onTogglePlaying: () -> Unit,
    saveState: SaveState,
    onSave: () -> Unit,
    favorite: Boolean,
    onShare: () -> Unit,
    onFavorite: () -> Unit,
    onInfo: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(ios.bar).navigationBarsPadding().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.clickable(enabled = canShare, onClick = onShare).padding(12.dp)) { ShareIcon(if (canShare) ios.blue else ios.separator, 28.dp) }
        Text(
            if (playing) "Stop" else "Play",
            color = ios.blue,
            fontSize = 16.sp,
            modifier = Modifier.clickable(onClick = onTogglePlaying).padding(12.dp),
        )
        if (saveState != SaveState.NotNeeded) {
            Text(
                if (saveState == SaveState.Saving) "Saving…" else "Save to Phone",
                color = if (saveState == SaveState.Ready) ios.blue else ios.separator,
                fontSize = 16.sp,
                modifier = Modifier.clickable(enabled = saveState == SaveState.Ready, onClick = onSave).padding(12.dp),
            )
        }
        Box(Modifier.clickable(onClick = onFavorite).padding(12.dp)) { HeartIcon(ios.blue, favorite, 28.dp) }
        Box(Modifier.clickable(onClick = onInfo).padding(12.dp)) { InfoIcon(ios.blue, 28.dp) }
    }
}

@Composable
private fun InfoPanel(entry: LibraryEntry, onClose: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val locale = remember { Locale.getDefault() }
    val taken = Instant.ofEpochMilli(entry.takenAt).atZone(zone).toLocalDate()
    val where = when {
        entry.isOnPhone && entry.isBackedUp -> "On this phone and backed up to your server"
        entry.isOnPhone -> "Only on this phone. Not backed up yet."
        else -> "On your server. Not on this phone."
    }
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = onClose)) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(ios.groupedBackground)
                .clickable(enabled = false) {}
                .navigationBarsPadding()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Info", color = ios.label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            InfoRow("File", entry.key.name)
            InfoRow("Taken", "${dayLabel(taken, LocalDate.now(zone), locale)}, ${timeLabel(entry.takenAt, zone, locale)}")
            InfoRow("Type", if (entry.isVideo) "Video" else "Photo")
            InfoRow("Size", formatBytes(entry.key.size))
            InfoRow("Where", where)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(label, color = ios.secondaryLabel, fontSize = 12.sp)
        Text(value, color = ios.label, fontSize = 16.sp)
    }
}

@Composable
private fun PhotoPage(entry: LibraryEntry, media: LibraryMedia, onZoomChanged: (Boolean) -> Unit, onToggleBars: () -> Unit, onClose: () -> Unit) {
    var problem by remember(entry.id) { mutableStateOf<String?>(null) }
    var wantsFullQuality by remember(entry.id) { mutableStateOf(false) }
    val showingPreview = media.opensAsPreview(entry) && !wantsFullQuality
    val serverPreview = rememberServerPreview(entry, media, enabled = showingPreview)
    val photo by produceState<ImageBitmap?>(null, entry.id, media.allowServerDownloads, showingPreview) {
        if (media.waitsForWifi(entry)) {
            problem = WAIT_FOR_WIFI_BROWSE_MESSAGE
            return@produceState
        }
        problem = null
        if (showingPreview) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                val onPhone = media.phoneItemFor(entry)
                val bytes = if (onPhone != null) {
                    media.resolver.openInputStream(onPhone.uri)?.use { it.readBytes() }
                } else {
                    entry.serverId?.let { media.client.downloadOriginal(it) }
                }
                (bytes?.let { Thumbnails.decode(it, FULL_PHOTO_MAX_SIDE_PIXELS) })?.asImageBitmap()
                    ?: run { problem = "This picture can't be shown here."; null }
            } catch (error: Exception) {
                problem = error.message ?: "Could not load this picture."
                null
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val shown = photo
        val message = problem
        when {
            shown != null -> ZoomableImage(shown, onZoomChanged, onToggleBars, onClose)
            message != null -> Text(message, color = ios.secondaryLabel, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
            showingPreview -> PreviewWithButton(
                preview = serverPreview,
                note = "Showing a small preview to save mobile data.",
                buttonLabel = "Load full quality",
                textColor = ios.secondaryLabel,
                onClick = { wantsFullQuality = true },
            )
            else -> CircularProgressIndicator(color = ios.secondaryLabel)
        }
    }
}

/** The small preview the server holds for a picture (about 50 KB), or null while it loads or if there is none. */
@Composable
private fun rememberServerPreview(entry: LibraryEntry, media: LibraryMedia, enabled: Boolean): ImageBitmap? {
    val preview by produceState<ImageBitmap?>(null, entry.id, enabled) {
        val serverId = entry.serverId
        value = if (!enabled || serverId == null || !entry.serverHasPreview) {
            null
        } else {
            withContext(Dispatchers.IO) {
                try {
                    val bytes = media.serverPreviewBytes(serverId)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
    return preview
}

/** A preview filling the screen with a note and a button underneath that asks for the real thing. */
@Composable
private fun PreviewWithButton(preview: ImageBitmap?, note: String, buttonLabel: String, textColor: Color, onClick: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        if (preview != null) Image(preview, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(note, color = textColor, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp))
            Button(onClick = onClick) { Text(buttonLabel) }
        }
    }
}

/**
 * Pinch to zoom, drag to look around once zoomed, double-tap to zoom in or out. When not zoomed in, one-finger
 * movements are left alone so the pager can swipe sideways, and a long pull downward closes the picture.
 */
@Composable
private fun ZoomableImage(bitmap: ImageBitmap, onZoomChanged: (Boolean) -> Unit, onTap: () -> Unit, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }

    fun keepInside(candidate: Offset, atScale: Float): Offset {
        val limitX = area.width * (atScale - 1f) / 2f
        val limitY = area.height * (atScale - 1f) / 2f
        return Offset(candidate.x.coerceIn(-limitX, limitX), candidate.y.coerceIn(-limitY, limitY))
    }

    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { area = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tapAt ->
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val centre = Offset(area.width / 2f, area.height / 2f)
                            scale = DOUBLE_TAP_ZOOM
                            offset = keepInside((centre - tapAt) * (DOUBLE_TAP_ZOOM - 1f), DOUBLE_TAP_ZOOM)
                        }
                        onZoomChanged(scale > 1f)
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var draggedX = 0f
                    var draggedY = 0f
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2) {
                            val newScale = (scale * event.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                            val change = newScale / scale
                            val centre = Offset(area.width / 2f, area.height / 2f)
                            offset = keepInside(offset * change + (event.calculateCentroid() - centre) * (1f - change) + event.calculatePan(), newScale)
                            scale = newScale
                            onZoomChanged(scale > 1f)
                            event.changes.forEach { it.consume() }
                        } else if (scale > 1f) {
                            // Only claim touches that really move, so a plain tap still reaches the tap handler.
                            val pan = event.calculatePan()
                            if (pan != Offset.Zero) {
                                offset = keepInside(offset + pan, scale)
                                event.changes.forEach { it.consume() }
                            }
                        } else {
                            val pan = event.calculatePan()
                            draggedX += pan.x
                            draggedY += pan.y
                        }
                    } while (event.changes.any { it.pressed })
                    if (scale < 1.02f) {
                        scale = 1f
                        offset = Offset.Zero
                        onZoomChanged(false)
                        if (draggedY > SWIPE_DOWN_TO_CLOSE_PIXELS && abs(draggedX) < draggedY / 2f) onClose()
                    }
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

@Composable
private fun VideoPage(entry: LibraryEntry, media: LibraryMedia) {
    if (media.waitsForWifi(entry)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(WAIT_FOR_WIFI_BROWSE_MESSAGE, color = ios.secondaryLabel, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
        }
        return
    }
    var wantsToPlay by remember(entry.id) { mutableStateOf(false) }
    if (media.opensAsPreview(entry) && !wantsToPlay) {
        PreviewWithButton(
            preview = rememberServerPreview(entry, media, enabled = true),
            note = "Videos use a lot of mobile data.",
            buttonLabel = "Play anyway",
            textColor = Color.White,
            onClick = { wantsToPlay = true },
        )
        return
    }
    val context = LocalContext.current
    val video = remember(entry.id) { VideoView(context) }
    DisposableEffect(entry.id) { onDispose { video.stopPlayback() } }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            val controls = MediaController(context)
            controls.setAnchorView(video)
            video.setMediaController(controls)
            video.setOnPreparedListener { it.start() }
            val onPhone = media.phoneItemFor(entry)
            when {
                onPhone != null -> video.setVideoURI(onPhone.uri)
                entry.serverId != null -> video.setVideoURI(Uri.parse(media.client.fileUrl(entry.serverId)), media.client.authorizationHeaders)
            }
            FrameLayout(context).apply {
                addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
            }
        },
    )
}
