package com.alexgu.alexphotos

import kotlin.math.abs
import kotlin.math.min

/*
 * The photo editor's model, with no Android in it so it can be tested. Positions inside the picture are always
 * "normalised": 0 to 1 across and down the picture as it looks after rotating and flipping, so what is drawn on it
 * lines up at any resolution, from the small preview on screen to the full-size picture that is saved.
 */

data class NormPoint(val x: Float, val y: Float)

/** A rectangle inside the picture, as fractions of its width and height. */
data class NormRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    companion object {
        val FULL = NormRect(0f, 0f, 1f, 1f)
    }
}

/** The shapes the crop box can be locked to. [ratio] is width divided by height, or null when free. */
enum class AspectChoice(val label: String, val ratio: Float?) {
    FREE("Free", null),
    ORIGINAL("Original", null),
    SQUARE("Square", 1f),
    FOUR_BY_THREE("4:3", 4f / 3f),
    SIXTEEN_BY_NINE("16:9", 16f / 9f),
}

/** The parts of the crop box a finger can grab. */
enum class CropHandle { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, LEFT, RIGHT, TOP, BOTTOM, INSIDE }

enum class OrientationStep { ROTATE_CLOCKWISE, FLIP_HORIZONTALLY }

enum class MarkupKind { STROKE, TEXT }

/** A line drawn with a finger. The width is a fraction of the picture's shorter side. */
data class Stroke(val argb: Long, val widthFraction: Float, val points: List<NormPoint>)

/** A piece of text placed on the picture. The size is a fraction of the picture's height; [center] is its middle. */
data class TextItem(val text: String, val center: NormPoint, val argb: Long, val sizeFraction: Float)

/** A picture's look: the same filters the iPhone offers, as a handful of colour recipes. */
enum class PhotoFilter(val label: String) {
    NONE("Original"),
    VIVID("Vivid"),
    WARM("Warm"),
    COOL("Cool"),
    MONO("Mono"),
    SEPIA("Sepia"),
    FADE("Fade"),
}

/** Each is from -1 (least) to 1 (most), with 0 meaning unchanged. */
data class Adjustments(val brightness: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f) {
    val isUnchanged: Boolean get() = brightness == 0f && contrast == 0f && saturation == 0f
}

/**
 * Everything done to one picture so far. [sourceWidth] and [sourceHeight] are the picture as it was opened;
 * [orientation] lists the rotations and flips in the order they were made; [crop], [strokes] and [texts] are in the
 * normalised coordinates of the picture after those rotations and flips.
 */
data class EditState(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val orientation: List<OrientationStep> = emptyList(),
    val crop: NormRect = NormRect.FULL,
    val aspect: AspectChoice = AspectChoice.FREE,
    val adjustments: Adjustments = Adjustments(),
    val filter: PhotoFilter = PhotoFilter.NONE,
    val strokes: List<Stroke> = emptyList(),
    val texts: List<TextItem> = emptyList(),
    /** Which kind of markup was added at each step, so Undo can take back the newest of either kind. */
    val markupOrder: List<MarkupKind> = emptyList(),
) {
    private val turned: Boolean get() = orientation.count { it == OrientationStep.ROTATE_CLOCKWISE } % 2 == 1

    /** The picture's size after rotating, before cropping. */
    val orientedWidth: Int get() = if (turned) sourceHeight else sourceWidth
    val orientedHeight: Int get() = if (turned) sourceWidth else sourceHeight

    /** The size of the picture that would be saved. */
    val outputWidth: Int get() = (crop.width * orientedWidth).toInt().coerceAtLeast(1)
    val outputHeight: Int get() = (crop.height * orientedHeight).toInt().coerceAtLeast(1)

    val hasChanges: Boolean
        get() = orientation.isNotEmpty() || crop != NormRect.FULL || !adjustments.isUnchanged ||
            filter != PhotoFilter.NONE || strokes.isNotEmpty() || texts.isNotEmpty()

    fun rotatedClockwise(): EditState = copy(
        orientation = orientation + OrientationStep.ROTATE_CLOCKWISE,
        crop = rotateRectClockwise(crop),
        strokes = strokes.map { it.copy(points = it.points.map(::rotatePointClockwise)) },
        texts = texts.map { it.copy(center = rotatePointClockwise(it.center)) },
        aspect = if (aspect == AspectChoice.ORIGINAL) AspectChoice.FREE else aspect,
    )

    fun flippedHorizontally(): EditState = copy(
        orientation = orientation + OrientationStep.FLIP_HORIZONTALLY,
        crop = flipRectHorizontally(crop),
        strokes = strokes.map { it.copy(points = it.points.map(::flipPointHorizontally)) },
        texts = texts.map { it.copy(center = flipPointHorizontally(it.center)) },
    )

    /** Takes back the newest piece of drawing or text. */
    fun withoutLastMarkup(): EditState = when (markupOrder.lastOrNull()) {
        MarkupKind.TEXT -> copy(texts = texts.dropLast(1), markupOrder = markupOrder.dropLast(1))
        MarkupKind.STROKE -> copy(strokes = strokes.dropLast(1), markupOrder = markupOrder.dropLast(1))
        null -> this
    }

    val hasMarkup: Boolean get() = markupOrder.isNotEmpty()

    fun withStroke(stroke: Stroke): EditState = copy(strokes = strokes + stroke, markupOrder = markupOrder + MarkupKind.STROKE)

    fun withText(item: TextItem): EditState = copy(texts = texts + item, markupOrder = markupOrder + MarkupKind.TEXT)

    /** Locks the crop box to a shape, making the largest box of that shape that fits the picture, in the middle. */
    fun withAspect(choice: AspectChoice): EditState {
        val ratio = when (choice) {
            AspectChoice.FREE -> null
            AspectChoice.ORIGINAL -> orientedWidth.toFloat() / orientedHeight
            else -> choice.ratio
        }
        val box = if (ratio == null) crop else cropToAspect(orientedWidth, orientedHeight, ratio)
        return copy(aspect = choice, crop = box)
    }

    /** The shape the crop box is locked to, or null when it can be any shape. */
    val lockedRatio: Float?
        get() = when (aspect) {
            AspectChoice.FREE -> null
            AspectChoice.ORIGINAL -> orientedWidth.toFloat() / orientedHeight
            else -> aspect.ratio
        }
}

/** Turning a picture 90 degrees clockwise moves its top-left corner to the top-right. */
fun rotatePointClockwise(p: NormPoint) = NormPoint(1f - p.y, p.x)

fun rotateRectClockwise(r: NormRect) = NormRect(1f - r.bottom, r.left, 1f - r.top, r.right)

fun flipPointHorizontally(p: NormPoint) = NormPoint(1f - p.x, p.y)

fun flipRectHorizontally(r: NormRect) = NormRect(1f - r.right, r.top, 1f - r.left, r.bottom)

/** The largest box with width divided by height equal to [ratio] that fits inside the picture, in its middle. */
fun cropToAspect(pictureWidth: Int, pictureHeight: Int, ratio: Float): NormRect {
    val pictureRatio = pictureWidth.toFloat() / pictureHeight
    return if (ratio >= pictureRatio) {
        val height = pictureRatio / ratio
        NormRect(0f, (1f - height) / 2f, 1f, (1f + height) / 2f)
    } else {
        val width = ratio / pictureRatio
        NormRect((1f - width) / 2f, 0f, (1f + width) / 2f, 1f)
    }
}

/** The smallest crop box allowed, as a fraction of the picture's shorter side. */
const val MINIMUM_CROP_FRACTION = 0.1f

/**
 * Moves a handle of the crop box to [to] (a position in the picture, 0 to 1). The box stays inside the picture,
 * never gets smaller than [MINIMUM_CROP_FRACTION] of the shorter side, and keeps its shape when [ratio] is set
 * (only the corners resize a locked box). Dragging [CropHandle.INSIDE] is done with [moveCrop] instead.
 */
fun dragCropHandle(rect: NormRect, handle: CropHandle, to: NormPoint, pictureWidth: Int, pictureHeight: Int, ratio: Float?): NormRect {
    val x = to.x.coerceIn(0f, 1f)
    val y = to.y.coerceIn(0f, 1f)
    val minWidth = MINIMUM_CROP_FRACTION * min(pictureWidth, pictureHeight) / pictureWidth
    val minHeight = MINIMUM_CROP_FRACTION * min(pictureWidth, pictureHeight) / pictureHeight

    if (ratio != null) {
        val corner = when (handle) {
            CropHandle.TOP_LEFT, CropHandle.TOP_RIGHT, CropHandle.BOTTOM_LEFT, CropHandle.BOTTOM_RIGHT -> handle
            else -> return rect
        }
        // The opposite corner stays put; the box always lies on the dragged corner's own side of it.
        val toLeft = corner == CropHandle.TOP_LEFT || corner == CropHandle.BOTTOM_LEFT
        val toUp = corner == CropHandle.TOP_LEFT || corner == CropHandle.TOP_RIGHT
        val anchorX = if (toLeft) rect.right else rect.left
        val anchorY = if (toUp) rect.bottom else rect.top
        var widthPx = ((if (toLeft) anchorX - x else x - anchorX) * pictureWidth).coerceAtLeast(0f)
        var heightPx = ((if (toUp) anchorY - y else y - anchorY) * pictureHeight).coerceAtLeast(0f)
        // The largest box of the right shape that fits between the anchor and the finger.
        if (heightPx <= 0f || widthPx / heightPx > ratio) widthPx = heightPx * ratio else heightPx = widthPx / ratio
        val smallest = MINIMUM_CROP_FRACTION * min(pictureWidth, pictureHeight)
        if (widthPx < smallest) {
            widthPx = smallest
            heightPx = widthPx / ratio
        }
        if (heightPx < smallest) {
            heightPx = smallest
            widthPx = heightPx * ratio
        }
        // Never leave the picture, even if that makes the box a little smaller than the minimum.
        val roomX = (if (toLeft) anchorX else 1f - anchorX) * pictureWidth
        val roomY = (if (toUp) anchorY else 1f - anchorY) * pictureHeight
        val fit = min(1f, min(roomX / widthPx, roomY / heightPx))
        widthPx *= fit
        heightPx *= fit
        val width = widthPx / pictureWidth
        val height = heightPx / pictureHeight
        val left = if (toLeft) anchorX - width else anchorX
        val top = if (toUp) anchorY - height else anchorY
        return NormRect(left, top, left + width, top + height)
    }

    if (handle == CropHandle.INSIDE) return rect
    // A handle only moves its own edges; the others stay where they were.
    val movesLeft = handle == CropHandle.TOP_LEFT || handle == CropHandle.BOTTOM_LEFT || handle == CropHandle.LEFT
    val movesRight = handle == CropHandle.TOP_RIGHT || handle == CropHandle.BOTTOM_RIGHT || handle == CropHandle.RIGHT
    val movesTop = handle == CropHandle.TOP_LEFT || handle == CropHandle.TOP_RIGHT || handle == CropHandle.TOP
    val movesBottom = handle == CropHandle.BOTTOM_LEFT || handle == CropHandle.BOTTOM_RIGHT || handle == CropHandle.BOTTOM
    return NormRect(
        left = if (movesLeft) x.coerceAtMost(rect.right - minWidth) else rect.left,
        top = if (movesTop) y.coerceAtMost(rect.bottom - minHeight) else rect.top,
        right = if (movesRight) x.coerceAtLeast(rect.left + minWidth) else rect.right,
        bottom = if (movesBottom) y.coerceAtLeast(rect.top + minHeight) else rect.bottom,
    )
}

/** Slides the whole crop box by a fraction of the picture, keeping it inside. */
fun moveCrop(rect: NormRect, dx: Float, dy: Float): NormRect {
    val shiftX = dx.coerceIn(-rect.left, 1f - rect.right)
    val shiftY = dy.coerceIn(-rect.top, 1f - rect.bottom)
    return NormRect(rect.left + shiftX, rect.top + shiftY, rect.right + shiftX, rect.bottom + shiftY)
}

/** Which part of the crop box a touch at [at] is grabbing, or null if it is too far away. [reach] is in the same units as the points. */
fun cropHandleAt(rect: NormRect, at: NormPoint, reachX: Float, reachY: Float): CropHandle? {
    fun near(a: Float, b: Float, reach: Float) = abs(a - b) <= reach
    val nearLeft = near(at.x, rect.left, reachX)
    val nearRight = near(at.x, rect.right, reachX)
    val nearTop = near(at.y, rect.top, reachY)
    val nearBottom = near(at.y, rect.bottom, reachY)
    val insideX = at.x > rect.left - reachX && at.x < rect.right + reachX
    val insideY = at.y > rect.top - reachY && at.y < rect.bottom + reachY
    return when {
        nearLeft && nearTop -> CropHandle.TOP_LEFT
        nearRight && nearTop -> CropHandle.TOP_RIGHT
        nearLeft && nearBottom -> CropHandle.BOTTOM_LEFT
        nearRight && nearBottom -> CropHandle.BOTTOM_RIGHT
        nearLeft && insideY -> CropHandle.LEFT
        nearRight && insideY -> CropHandle.RIGHT
        nearTop && insideX -> CropHandle.TOP
        nearBottom && insideX -> CropHandle.BOTTOM
        at.x > rect.left && at.x < rect.right && at.y > rect.top && at.y < rect.bottom -> CropHandle.INSIDE
        else -> null
    }
}
