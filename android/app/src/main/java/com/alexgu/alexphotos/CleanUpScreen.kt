package com.alexgu.alexphotos

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val TrashRed = Color(0xFFE5483D)
private val KeepGreen = Color(0xFF2FAE5B)
private const val SWIPE_FRACTION_TO_DECIDE = 0.3f
private const val FLY_OFF_MILLISECONDS = 180

/** How many screen widths a decided picture slides before it is gone. */
private const val FLY_OFF_WIDTHS = 1.3f

/**
 * Clean up: pictures come up one at a time in random order; swipe left to mark one for the trash and right to keep it.
 * Done leads to a final screen that lists what was marked and asks before anything is deleted.
 */
@Composable
fun CleanUpScreen(library: LibraryViewModel, media: LibraryMedia, onDelete: (List<LibraryEntry>) -> Unit) {
    val session = library.cleanUp ?: return
    if (library.reviewingCleanUp) {
        BackHandler(enabled = !library.deleting, onBack = library::backToSwiping)
        ReviewScreen(session, media, library, onDelete)
    } else {
        BackHandler(onBack = library::finishSwiping)
        SwipeScreen(session, media, library)
    }
}

@Composable
private fun SwipeScreen(session: CleanUpSession, media: LibraryMedia, library: LibraryViewModel) {
    Column(Modifier.fillMaxSize().background(ios.background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Clean Up", color = ios.label, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${session.position} of ${session.total} looked at · ${session.markedForTrash.size} for the trash",
                    color = ios.secondaryLabel,
                    fontSize = 14.sp,
                )
            }
            Text(
                "Done",
                color = ios.blue,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = library::finishSwiping).padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            val entry = session.current
            if (entry == null) {
                AllLookedAt(session, onShowKeptAgain = library::showKeptPicturesAgain)
            } else {
                // A new card for every picture, so its swipe position starts fresh.
                key(entry.id) {
                    SwipeCard(entry, media, onTrash = library::swipeToTrash, onKeep = library::swipeToKeep)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = library::swipeToTrash,
                enabled = session.current != null,
                colors = ButtonDefaults.buttonColors(containerColor = TrashRed),
                modifier = Modifier.weight(1f),
            ) { Text("Trash") }
            OutlinedButton(onClick = library::undoSwipe, enabled = session.decisions.isNotEmpty()) { Text("Undo") }
            Button(
                onClick = library::swipeToKeep,
                enabled = session.current != null,
                colors = ButtonDefaults.buttonColors(containerColor = KeepGreen),
                modifier = Modifier.weight(1f),
            ) { Text("Keep") }
        }
        Text(
            "Swipe left to trash, right to keep.",
            color = ios.secondaryLabel,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun SwipeCard(entry: LibraryEntry, media: LibraryMedia, onTrash: () -> Unit, onKeep: () -> Unit) {
    // How far the picture has been dragged sideways. Updated at once while the finger moves, and animated on release.
    var dragX by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    var widthPx by remember { mutableFloatStateOf(1f) }
    val decideAt = widthPx * SWIPE_FRACTION_TO_DECIDE
    val zone = remember { ZoneId.systemDefault() }
    val locale = remember { Locale.getDefault() }

    Box(Modifier.fillMaxSize().onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }) {
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(dragX.roundToInt(), 0) }
                .graphicsLayer { rotationZ = dragX / widthPx * 10f }
                .clip(RoundedCornerShape(18.dp))
                .background(ios.card)
                .pointerInput(entry.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val target = when {
                                dragX <= -decideAt -> -widthPx * FLY_OFF_WIDTHS
                                dragX >= decideAt -> widthPx * FLY_OFF_WIDTHS
                                else -> 0f
                            }
                            scope.launch {
                                Animatable(dragX).animateTo(target, tween(FLY_OFF_MILLISECONDS)) { dragX = value }
                                if (target < 0f) onTrash() else if (target > 0f) onKeep()
                            }
                        },
                        onDragCancel = { scope.launch { Animatable(dragX).animateTo(0f, tween(FLY_OFF_MILLISECONDS)) { dragX = value } } },
                    ) { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount
                    }
                },
        ) {
            EntryThumbnail(entry, media, 640, Modifier.fillMaxSize(), ContentScale.Fit)
            val pull = (abs(dragX) / decideAt).coerceIn(0f, 1f)
            if (dragX < 0f) StampLabel("TRASH", TrashRed, Alignment.TopEnd, pull)
            if (dragX > 0f) StampLabel("KEEP", KeepGreen, Alignment.TopStart, pull)
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x99000000)).padding(12.dp),
            ) {
                Text(
                    dayLabel(Instant.ofEpochMilli(entry.takenAt).atZone(zone).toLocalDate(), java.time.LocalDate.now(zone), locale) +
                        ", " + timeLabel(entry.takenAt, zone, locale) + if (entry.isVideo) "  ·  Video" else "",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(whereItIs(entry), color = if (onlyOnPhone(listOf(entry)).isEmpty()) Color(0xFFDDDDDD) else Color(0xFFFFC857), fontSize = 13.sp)
            }
        }
    }
}

private fun whereItIs(entry: LibraryEntry): String = when {
    entry.isOnPhone && entry.isBackedUp -> "On this phone and on your server"
    entry.isOnPhone -> "Only on this phone — not backed up"
    else -> "Only on your server"
}

@Composable
private fun StampLabel(text: String, color: Color, corner: Alignment, strength: Float) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = corner) {
        Text(
            text,
            color = color,
            fontSize = 34.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier
                .alpha(strength)
                .border(3.dp, color, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun AllLookedAt(session: CleanUpSession, onShowKeptAgain: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
        Text(
            if (session.total == 0) "Nothing left to look at" else "You have been through every picture",
            color = ios.label,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            "Tap Done to see what you marked for the trash. Pictures you kept are not shown again next time.",
            color = ios.secondaryLabel,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        OutlinedButton(onClick = onShowKeptAgain, modifier = Modifier.padding(top = 16.dp)) { Text("Show kept pictures again") }
    }
}

/** The final question: everything marked for the trash, one tap on a picture to rescue it, and a confirmation. */
@Composable
private fun ReviewScreen(session: CleanUpSession, media: LibraryMedia, library: LibraryViewModel, onDelete: (List<LibraryEntry>) -> Unit) {
    val marked = session.markedForTrash
    val risky = onlyOnPhone(marked)
    Column(Modifier.fillMaxSize().background(ios.groupedBackground).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(
                if (marked.size == 1) "Delete 1 picture?" else "Delete ${marked.size} pictures?",
                color = ios.label,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "They move to the trash on this phone and on your server, and stay there for 30 days. " +
                    "Tap a picture to take it off the list.",
                color = ios.secondaryLabel,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (risky.isNotEmpty()) {
                Text(
                    "${risky.size} of these are not backed up, so deleting them removes the only copy (the trash can still restore them).",
                    color = Color(0xFFB26A00),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(marked, key = { it.id }) { entry ->
                Box(Modifier.aspectRatio(1f).clickable(enabled = !library.deleting) { library.unmarkForTrash(entry) }) {
                    EntryThumbnail(entry, media, 256, Modifier.fillMaxSize())
                    if (onlyOnPhone(listOf(entry)).isNotEmpty()) {
                        Text(
                            "not backed up",
                            color = Color.White,
                            fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.BottomStart).background(Color(0xCCB26A00)).padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = library::leaveCleanUp, enabled = !library.deleting, modifier = Modifier.weight(1f)) {
                Text("Cancel")
            }
            Button(
                onClick = { onDelete(marked) },
                enabled = marked.isNotEmpty() && !library.deleting,
                colors = ButtonDefaults.buttonColors(containerColor = TrashRed),
                modifier = Modifier.weight(2f),
            ) {
                Text(if (library.deleting) "Deleting…" else if (marked.size == 1) "Delete 1 picture" else "Delete ${marked.size} pictures")
            }
        }
    }
}
