package com.alexgu.alexphotos

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

private const val SOURCE_MAX_SIDE_PIXELS = 4096
private const val PREVIEW_MAX_SIDE_PIXELS = 1600
private const val FILTER_THUMBNAIL_PIXELS = 160

private val EditorBlack = Color(0xFF000000)
private val EditorPanel = Color(0xFF1C1C1E)
private val EditorText = Color.White
private val EditorSecondary = Color(0xFF8E8E93)
private val EditorBlue = Color(0xFF0A84FF)

private val PEN_WIDTHS = listOf(0.004f, 0.009f, 0.018f)
private val TEXT_SIZES = listOf(0.04f, 0.07f, 0.11f)
private val MARKUP_COLOURS = listOf(0xFF000000, 0xFFFFFFFF, 0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF0A84FF, 0xFFAF52DE)

private enum class EditMode(val label: String) {
    CROP("Crop"),
    ADJUST("Adjust"),
    FILTERS("Filters"),
    MARKUP("Markup"),
}

private enum class MarkupTool(val label: String) { PEN("Pen"), TEXT("Text") }

/** One picture being edited: the opened picture, what has been done to it, and a screen-sized preview. */
class EditorSession(val source: Bitmap) {
    var state by mutableStateOf(EditState(source.width, source.height))
        private set
    var preview by mutableStateOf(EditRenderer.orientedPreview(source, state, PREVIEW_MAX_SIDE_PIXELS))
        private set

    /** A small copy, turned the same way as the picture, used to show what each filter looks like. */
    var filterThumbnail by mutableStateOf(EditRenderer.orientedPreview(source, state, FILTER_THUMBNAIL_PIXELS))
        private set

    fun update(change: (EditState) -> EditState) {
        state = change(state)
    }

    fun rotate() {
        state = state.rotatedClockwise()
        rebuildPreviews()
    }

    fun flip() {
        state = state.flippedHorizontally()
        rebuildPreviews()
    }

    private fun rebuildPreviews() {
        preview = EditRenderer.orientedPreview(source, state, PREVIEW_MAX_SIDE_PIXELS)
        filterThumbnail = EditRenderer.orientedPreview(source, state, FILTER_THUMBNAIL_PIXELS)
    }
}

private sealed interface EditorLoad {
    data object Loading : EditorLoad
    data class Failed(val message: String) : EditorLoad
    data class Ready(val session: EditorSession) : EditorLoad
}

/** Where the picture sits inside the editing area, and the conversions between screen positions and the picture. */
private data class FitRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    fun toNorm(point: Offset) = NormPoint(((point.x - left) / width).coerceIn(0f, 1f), ((point.y - top) / height).coerceIn(0f, 1f))
    fun toNormUnclamped(point: Offset) = NormPoint((point.x - left) / width, (point.y - top) / height)
    fun toScreen(point: NormPoint) = Offset(left + point.x * width, top + point.y * height)
}

private fun fitInside(areaWidth: Float, areaHeight: Float, pictureWidth: Int, pictureHeight: Int, margin: Float): FitRect {
    val availableWidth = (areaWidth - 2 * margin).coerceAtLeast(1f)
    val availableHeight = (areaHeight - 2 * margin).coerceAtLeast(1f)
    val scale = min(availableWidth / pictureWidth, availableHeight / pictureHeight)
    val width = pictureWidth * scale
    val height = pictureHeight * scale
    return FitRect((areaWidth - width) / 2f, (areaHeight - height) / 2f, width, height)
}

private fun editedName(entry: LibraryEntry): String {
    val base = entry.key.name.substringBeforeLast('.', entry.key.name)
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    return "${base}_edited_$stamp.jpg"
}

/**
 * The photo editor: crop and rotate, adjust the light and colour, apply a filter, and draw or write on a picture.
 * Done saves the result as a new picture; the original is never changed.
 */
@Composable
fun EditorScreen(entry: LibraryEntry, media: LibraryMedia, onCancel: () -> Unit, onSaved: (Uri) -> Unit) {
    val loaded by produceState<EditorLoad>(EditorLoad.Loading, entry.id, media.allowServerDownloads) {
        if (media.waitsForWifi(entry)) {
            value = EditorLoad.Failed(WAIT_FOR_WIFI_BROWSE_MESSAGE)
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            try {
                val onPhone = media.phoneItemFor(entry)
                val bytes = if (onPhone != null) {
                    media.resolver.openInputStream(onPhone.uri)?.use { it.readBytes() }
                } else {
                    entry.serverId?.let { media.client.downloadOriginal(it) }
                }
                val bitmap = bytes?.let { Thumbnails.decode(it, SOURCE_MAX_SIDE_PIXELS) }
                if (bitmap == null) EditorLoad.Failed("This picture can't be edited here.") else EditorLoad.Ready(EditorSession(bitmap))
            } catch (error: Exception) {
                EditorLoad.Failed(error.message ?: "Could not open this picture.")
            } catch (error: OutOfMemoryError) {
                EditorLoad.Failed("This picture is too large to edit on this phone.")
            }
        }
    }
    Box(Modifier.fillMaxSize().background(EditorBlack)) {
        when (val state = loaded) {
            EditorLoad.Loading -> {
                BackHandler(onBack = onCancel)
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = EditorText)
                    Text("Opening the picture…", color = EditorSecondary, modifier = Modifier.padding(top = 12.dp))
                    TextButton(onClick = onCancel) { Text("Cancel", color = EditorBlue) }
                }
            }
            is EditorLoad.Failed -> {
                BackHandler(onBack = onCancel)
                Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.message, color = EditorText)
                    TextButton(onClick = onCancel) { Text("Close", color = EditorBlue) }
                }
            }
            is EditorLoad.Ready -> EditorContent(entry, state.session, media, onCancel, onSaved)
        }
    }
}

@Composable
private fun EditorContent(entry: LibraryEntry, session: EditorSession, media: LibraryMedia, onCancel: () -> Unit, onSaved: (Uri) -> Unit) {
    var mode by remember { mutableStateOf(EditMode.CROP) }
    var tool by remember { mutableStateOf(MarkupTool.PEN) }
    var colour by remember { mutableStateOf(MARKUP_COLOURS[2]) }
    var sizeIndex by remember { mutableStateOf(1) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var askingToDiscard by remember { mutableStateOf(false) }
    var textPoint by remember { mutableStateOf<NormPoint?>(null) }
    val scope = rememberCoroutineScope()

    fun leave() {
        if (session.state.hasChanges) askingToDiscard = true else onCancel()
    }

    fun save() {
        if (saving || !session.state.hasChanges) return
        saving = true
        problem = null
        scope.launch {
            try {
                val uri = withContext(Dispatchers.Default) {
                    val picture = EditRenderer.renderFinal(session.source, session.state)
                    try {
                        EditRenderer.saveToGallery(media.resolver, picture, editedName(entry), entry.takenAt)
                    } finally {
                        picture.recycle()
                    }
                }
                onSaved(uri)
            } catch (error: OutOfMemoryError) {
                problem = "This picture is too large to save on this phone."
                saving = false
            } catch (error: Exception) {
                problem = error.message ?: "Could not save the picture."
                saving = false
            }
        }
    }

    BackHandler(onBack = ::leave)

    Column(Modifier.fillMaxSize()) {
        EditorTopBar(
            canUndo = mode == EditMode.MARKUP && session.state.hasMarkup,
            canSave = session.state.hasChanges && !saving,
            onCancel = ::leave,
            onUndo = { session.update { it.withoutLastMarkup() } },
            onDone = ::save,
        )
        EditCanvas(
            session = session,
            mode = mode,
            tool = tool,
            colour = colour,
            widthFraction = PEN_WIDTHS[sizeIndex],
            onAddText = { textPoint = it },
            modifier = Modifier.weight(1f),
        )
        problem?.let { Text(it, color = Color(0xFFFF453A), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        Column(Modifier.fillMaxWidth().background(EditorPanel).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(150.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
                when (mode) {
                    EditMode.CROP -> CropControls(session)
                    EditMode.ADJUST -> AdjustControls(session)
                    EditMode.FILTERS -> FilterControls(session)
                    EditMode.MARKUP -> MarkupControls(tool, { tool = it }, colour, { colour = it }, sizeIndex, { sizeIndex = it })
                }
            }
            ModeBar(mode) { mode = it }
        }
    }

    if (saving) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = EditorText)
                Text("Saving a copy…", color = EditorText, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
    if (askingToDiscard) {
        AlertDialog(
            onDismissRequest = { askingToDiscard = false },
            title = { Text("Discard your changes?") },
            text = { Text("Nothing has been saved yet. The original picture is not changed either way.") },
            confirmButton = { TextButton(onClick = onCancel) { Text("Discard", color = Color(0xFFFF453A)) } },
            dismissButton = { TextButton(onClick = { askingToDiscard = false }) { Text("Keep editing") } },
        )
    }
    textPoint?.let { point ->
        TextEntryDialog(
            onDismiss = { textPoint = null },
            onAdd = { text ->
                session.update { it.withText(TextItem(text, point, colour, TEXT_SIZES[sizeIndex])) }
                textPoint = null
            },
        )
    }
}

@Composable
private fun TextEntryDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add text") },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Text") }) },
        confirmButton = { TextButton(onClick = { onAdd(text.trim()) }, enabled = text.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun EditorTopBar(canUndo: Boolean, canSave: Boolean, onCancel: () -> Unit, onUndo: () -> Unit, onDone: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(EditorPanel).statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Cancel", color = EditorBlue, fontSize = 17.sp, modifier = Modifier.clickable(onClick = onCancel).padding(horizontal = 8.dp, vertical = 12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (canUndo) {
                Box(Modifier.clickable(onClick = onUndo).padding(12.dp)) { UndoIcon(EditorText, 24.dp) }
            }
        }
        Text(
            "Done",
            color = if (canSave) EditorBlue else EditorSecondary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(enabled = canSave, onClick = onDone).padding(horizontal = 8.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun ModeBar(selected: EditMode, onSelect: (EditMode) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        for (mode in EditMode.entries) {
            val colour = if (mode == selected) EditorBlue else EditorSecondary
            Column(
                Modifier.weight(1f).clickable { onSelect(mode) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (mode) {
                    EditMode.CROP -> CropIcon(colour, 26.dp)
                    EditMode.ADJUST -> AdjustIcon(colour, 26.dp)
                    EditMode.FILTERS -> FiltersIcon(colour, 26.dp)
                    EditMode.MARKUP -> MarkupIcon(colour, 26.dp)
                }
                Text(mode.label, color = colour, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color.White else EditorText,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) EditorBlue else Color(0xFF3A3A3C))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun CropControls(session: EditorSession) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(AspectChoice.entries.toList()) { choice ->
                Chip(choice.label, session.state.aspect == choice) { session.update { it.withAspect(choice) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.clickable { session.rotate() }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RotateIcon(EditorText, 26.dp)
                Text("Rotate", color = EditorText, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp))
            }
            Row(Modifier.clickable { session.flip() }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FlipIcon(EditorText, 26.dp)
                Text("Flip", color = EditorText, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp))
            }
            Text(
                "Reset",
                color = if (session.state.crop != NormRect.FULL) EditorBlue else EditorSecondary,
                fontSize = 15.sp,
                modifier = Modifier.clickable(enabled = session.state.crop != NormRect.FULL) {
                    session.update { it.copy(crop = NormRect.FULL, aspect = AspectChoice.FREE) }
                }.padding(8.dp),
            )
        }
    }
}

@Composable
private fun AdjustControls(session: EditorSession) {
    val adjustments = session.state.adjustments
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        AdjustSlider("Brightness", adjustments.brightness) { value -> session.update { it.copy(adjustments = it.adjustments.copy(brightness = value)) } }
        AdjustSlider("Contrast", adjustments.contrast) { value -> session.update { it.copy(adjustments = it.adjustments.copy(contrast = value)) } }
        AdjustSlider("Saturation", adjustments.saturation) { value -> session.update { it.copy(adjustments = it.adjustments.copy(saturation = value)) } }
    }
}

@Composable
private fun AdjustSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = EditorText, fontSize = 14.sp, modifier = Modifier.size(width = 90.dp, height = 24.dp))
        Slider(
            value = value,
            onValueChange = { onChange((it * 100f).roundToInt() / 100f) },
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(thumbColor = EditorBlue, activeTrackColor = EditorBlue, inactiveTrackColor = Color(0xFF3A3A3C)),
            modifier = Modifier.weight(1f).height(36.dp),
        )
        Text((value * 100).roundToInt().toString(), color = EditorSecondary, fontSize = 13.sp, modifier = Modifier.size(width = 36.dp, height = 24.dp))
    }
}

@Composable
private fun FilterControls(session: EditorSession) {
    val thumbnail = remember(session.filterThumbnail) { session.filterThumbnail.asImageBitmap() }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(PhotoFilter.entries.toList()) { filter ->
            val selected = session.state.filter == filter
            Column(
                Modifier.clickable { session.update { it.copy(filter = filter) } },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    bitmap = thumbnail,
                    contentDescription = filter.label,
                    contentScale = ContentScale.Crop,
                    colorFilter = recipeFilter(ColorMath.forFilter(filter)),
                    modifier = Modifier
                        .size(88.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(BorderStroke(if (selected) 3.dp else 0.dp, if (selected) EditorBlue else Color.Transparent), RoundedCornerShape(8.dp)),
                )
                Text(filter.label, color = if (selected) EditorBlue else EditorText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

private fun recipeFilter(recipe: FloatArray): ColorFilter? =
    if (recipe.contentEquals(ColorMath.IDENTITY)) null else ColorFilter.colorMatrix(ColorMatrix(recipe))

@Composable
private fun MarkupControls(
    tool: MarkupTool,
    onTool: (MarkupTool) -> Unit,
    colour: Long,
    onColour: (Long) -> Unit,
    sizeIndex: Int,
    onSize: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (choice in MarkupTool.entries) Chip(choice.label, tool == choice) { onTool(choice) }
            Text(
                if (tool == MarkupTool.PEN) "Draw with your finger" else "Tap the picture to add text",
                color = EditorSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            items(MARKUP_COLOURS) { value ->
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(value))
                        .border(BorderStroke(if (value == colour) 3.dp else 1.dp, if (value == colour) EditorBlue else Color(0xFF636366)), CircleShape)
                        .clickable { onColour(value) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Size", color = EditorSecondary, fontSize = 13.sp)
            for (index in PEN_WIDTHS.indices) {
                val dot = 10 + index * 7
                Box(
                    Modifier.size(34.dp).clip(CircleShape).clickable { onSize(index) }
                        .background(if (index == sizeIndex) Color(0xFF3A3A3C) else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(dot.dp).clip(CircleShape).background(EditorText))
                }
            }
        }
    }
}

/**
 * The picture being edited, with the crop box over it in Crop mode and a finger-drawing layer in Markup mode.
 * Everything is stored in the picture's own 0 to 1 coordinates so it lines up in the saved full-size picture.
 */
@Composable
private fun EditCanvas(
    session: EditorSession,
    mode: EditMode,
    tool: MarkupTool,
    colour: Long,
    widthFraction: Float,
    onAddText: (NormPoint) -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    var area by remember { mutableStateOf(IntSize.Zero) }
    var liveStroke by remember { mutableStateOf<List<NormPoint>>(emptyList()) }
    val image = remember(session.preview) { session.preview.asImageBitmap() }
    val margin = with(density) { 20.dp.toPx() }
    val fit = remember(area, image) { fitInside(area.width.toFloat(), area.height.toFloat(), image.width, image.height, margin) }
    val reach = with(density) { 30.dp.toPx() }
    val filter = remember(session.state.adjustments, session.state.filter) {
        recipeFilter(ColorMath.forEdit(session.state.adjustments, session.state.filter))
    }

    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged { area = it }
            .pointerInput(mode, tool, fit, colour, widthFraction) {
                if (area.width == 0) return@pointerInput
                when {
                    mode == EditMode.CROP -> {
                        var grabbed: CropHandle? = null
                        detectDragGestures(
                            onDragStart = { start ->
                                grabbed = cropHandleAt(session.state.crop, fit.toNormUnclamped(start), reach / fit.width, reach / fit.height)
                            },
                            onDragEnd = { grabbed = null },
                            onDragCancel = { grabbed = null },
                        ) { change, drag ->
                            change.consume()
                            val handle = grabbed ?: return@detectDragGestures
                            val state = session.state
                            val moved = if (handle == CropHandle.INSIDE) {
                                moveCrop(state.crop, drag.x / fit.width, drag.y / fit.height)
                            } else {
                                dragCropHandle(state.crop, handle, fit.toNorm(change.position), state.orientedWidth, state.orientedHeight, state.lockedRatio)
                            }
                            session.update { it.copy(crop = moved) }
                        }
                    }
                    mode == EditMode.MARKUP && tool == MarkupTool.PEN -> detectDragGestures(
                        onDragStart = { start -> liveStroke = listOf(fit.toNorm(start)) },
                        onDragEnd = {
                            if (liveStroke.isNotEmpty()) session.update { it.withStroke(Stroke(colour, widthFraction, liveStroke)) }
                            liveStroke = emptyList()
                        },
                        onDragCancel = { liveStroke = emptyList() },
                    ) { change, _ ->
                        change.consume()
                        liveStroke = liveStroke + fit.toNorm(change.position)
                    }
                    mode == EditMode.MARKUP -> detectTapGestures(onTap = { onAddText(fit.toNorm(it)) })
                }
            }
            .pointerInput(mode, tool, fit, colour, widthFraction) {
                // A tap with the pen leaves a dot.
                if (mode == EditMode.MARKUP && tool == MarkupTool.PEN && area.width > 0) {
                    detectTapGestures(onTap = { session.update { state -> state.withStroke(Stroke(colour, widthFraction, listOf(fit.toNorm(it)))) } })
                }
            },
    ) {
        if (area.width == 0) return@Canvas
        drawImage(
            image = image,
            dstOffset = IntOffset(fit.left.roundToInt(), fit.top.roundToInt()),
            dstSize = IntSize(fit.width.roundToInt(), fit.height.roundToInt()),
            colorFilter = filter,
        )
        val state = session.state
        val shortSide = min(fit.width, fit.height)
        fun drawStrokePath(points: List<NormPoint>, argb: Long, fraction: Float) {
            val width = fraction * shortSide
            if (points.size == 1) {
                drawCircle(Color(argb), radius = width / 2f, center = fit.toScreen(points[0]))
                return
            }
            val path = Path()
            points.forEachIndexed { index, point ->
                val at = fit.toScreen(point)
                if (index == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
            }
            drawPath(path, Color(argb), style = DrawStroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (stroke in state.strokes) drawStrokePath(stroke.points, stroke.argb, stroke.widthFraction)
        if (liveStroke.isNotEmpty()) drawStrokePath(liveStroke, colour, widthFraction)
        for (item in state.texts) {
            val layout = measurer.measure(
                AnnotatedString(item.text),
                TextStyle(color = Color(item.argb), fontSize = (item.sizeFraction * fit.height).toSp(), fontWeight = FontWeight.Bold),
            )
            val centre = fit.toScreen(item.center)
            drawText(layout, topLeft = Offset(centre.x - layout.size.width / 2f, centre.y - layout.size.height / 2f))
        }

        // Dim everything outside the crop box, and show the box's handles in Crop mode.
        val crop = state.crop
        val left = fit.left + crop.left * fit.width
        val top = fit.top + crop.top * fit.height
        val right = fit.left + crop.right * fit.width
        val bottom = fit.top + crop.bottom * fit.height
        if (crop != NormRect.FULL || mode == EditMode.CROP) {
            val dim = Color(if (mode == EditMode.CROP) 0x99000000 else 0xCC000000)
            drawRect(dim, Offset(fit.left, fit.top), Size(fit.width, top - fit.top))
            drawRect(dim, Offset(fit.left, bottom), Size(fit.width, fit.top + fit.height - bottom))
            drawRect(dim, Offset(fit.left, top), Size(left - fit.left, bottom - top))
            drawRect(dim, Offset(right, top), Size(fit.left + fit.width - right, bottom - top))
        }
        if (mode == EditMode.CROP) {
            val thin = 1.dp.toPx()
            val thick = 4.dp.toPx()
            val arm = 22.dp.toPx()
            drawRect(Color.White, Offset(left, top), Size(right - left, bottom - top), style = DrawStroke(width = thin))
            for (third in 1..2) {
                val x = left + (right - left) * third / 3f
                val y = top + (bottom - top) * third / 3f
                drawLine(Color(0x55FFFFFF), Offset(x, top), Offset(x, bottom), thin)
                drawLine(Color(0x55FFFFFF), Offset(left, y), Offset(right, y), thin)
            }
            for ((cornerX, directionX) in listOf(left to 1f, right to -1f)) {
                for ((cornerY, directionY) in listOf(top to 1f, bottom to -1f)) {
                    drawLine(Color.White, Offset(cornerX - directionX * thick / 2, cornerY), Offset(cornerX + directionX * arm, cornerY), thick, StrokeCap.Square)
                    drawLine(Color.White, Offset(cornerX, cornerY - directionY * thick / 2), Offset(cornerX, cornerY + directionY * arm), thick, StrokeCap.Square)
                }
            }
            if (state.lockedRatio == null) {
                val half = arm / 2f
                drawLine(Color.White, Offset((left + right) / 2 - half, top), Offset((left + right) / 2 + half, top), thick, StrokeCap.Square)
                drawLine(Color.White, Offset((left + right) / 2 - half, bottom), Offset((left + right) / 2 + half, bottom), thick, StrokeCap.Square)
                drawLine(Color.White, Offset(left, (top + bottom) / 2 - half), Offset(left, (top + bottom) / 2 + half), thick, StrokeCap.Square)
                drawLine(Color.White, Offset(right, (top + bottom) / 2 - half), Offset(right, (top + bottom) / 2 + half), thick, StrokeCap.Square)
            }
        }
    }
}
