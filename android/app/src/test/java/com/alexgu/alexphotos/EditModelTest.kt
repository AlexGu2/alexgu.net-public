package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EditModelTest {
    private val tolerance = 0.0001f

    private fun assertRect(expected: NormRect, actual: NormRect) {
        assertEquals(expected.left, actual.left, tolerance)
        assertEquals(expected.top, actual.top, tolerance)
        assertEquals(expected.right, actual.right, tolerance)
        assertEquals(expected.bottom, actual.bottom, tolerance)
    }

    private fun assertPoint(expected: NormPoint, actual: NormPoint) {
        assertEquals(expected.x, actual.x, tolerance)
        assertEquals(expected.y, actual.y, tolerance)
    }

    private fun pixelRatio(rect: NormRect, width: Int, height: Int) = rect.width * width / (rect.height * height)

    @Test
    fun turningClockwiseMovesTheTopLeftToTheTopRightAndFourTurnsComeFullCircle() {
        assertPoint(NormPoint(1f, 0f), rotatePointClockwise(NormPoint(0f, 0f)))
        assertPoint(NormPoint(1f, 1f), rotatePointClockwise(NormPoint(1f, 0f))) // top-right goes to bottom-right
        assertPoint(NormPoint(0f, 0f), rotatePointClockwise(NormPoint(0f, 1f))) // bottom-left goes to top-left
        var point = NormPoint(0.2f, 0.7f)
        repeat(4) { point = rotatePointClockwise(point) }
        assertPoint(NormPoint(0.2f, 0.7f), point)
    }

    @Test
    fun aCropBoxTurnsWithThePicture() {
        assertRect(NormRect(0.4f, 0.1f, 0.8f, 0.5f), rotateRectClockwise(NormRect(0.1f, 0.2f, 0.5f, 0.6f)))
        var box = NormRect(0.1f, 0.2f, 0.5f, 0.6f)
        repeat(4) { box = rotateRectClockwise(box) }
        assertRect(NormRect(0.1f, 0.2f, 0.5f, 0.6f), box)
    }

    @Test
    fun flippingMirrorsLeftAndRightAndFlippingTwiceIsNothing() {
        assertRect(NormRect(0.5f, 0.2f, 0.9f, 0.6f), flipRectHorizontally(NormRect(0.1f, 0.2f, 0.5f, 0.6f)))
        assertPoint(NormPoint(0.8f, 0.3f), flipPointHorizontally(NormPoint(0.2f, 0.3f)))
        assertRect(NormRect(0.1f, 0.2f, 0.5f, 0.6f), flipRectHorizontally(flipRectHorizontally(NormRect(0.1f, 0.2f, 0.5f, 0.6f))))
    }

    @Test
    fun rotatingSwapsTheSizeAndTheOutputFollowsTheCrop() {
        val state = EditState(4000, 3000)
        assertEquals(4000, state.orientedWidth)
        val turned = state.rotatedClockwise()
        assertEquals(3000, turned.orientedWidth)
        assertEquals(4000, turned.orientedHeight)
        assertEquals(state.orientedWidth, turned.rotatedClockwise().orientedWidth)

        val cropped = turned.copy(crop = NormRect(0f, 0f, 0.5f, 0.25f))
        assertEquals(1500, cropped.outputWidth)
        assertEquals(1000, cropped.outputHeight)
    }

    @Test
    fun drawingAndTextTurnAndFlipWithThePictureAndFourTurnsRestoreThem() {
        val stroke = Stroke(0xFFFF0000, 0.01f, listOf(NormPoint(0.1f, 0.1f), NormPoint(0.9f, 0.3f)))
        val text = TextItem("Hi", NormPoint(0.25f, 0.75f), 0xFFFFFFFF, 0.05f)
        var state = EditState(4000, 3000).withStroke(stroke).withText(text).copy(crop = NormRect(0.1f, 0.2f, 0.5f, 0.6f))
        val start = state
        repeat(4) { state = state.rotatedClockwise() }
        assertRect(start.crop, state.crop)
        assertPoint(start.texts[0].center, state.texts[0].center)
        assertPoint(start.strokes[0].points[1], state.strokes[0].points[1])

        val flipped = start.flippedHorizontally()
        assertPoint(NormPoint(0.75f, 0.75f), flipped.texts[0].center)
        assertPoint(NormPoint(0.9f, 0.1f), flipped.strokes[0].points[0])
    }

    @Test
    fun undoTakesBackTheNewestDrawingOrTextInTheOrderTheyWereAdded() {
        val stroke = Stroke(0xFF000000, 0.01f, listOf(NormPoint(0f, 0f)))
        val text = TextItem("A", NormPoint(0.5f, 0.5f), 0xFF000000, 0.05f)
        val state = EditState(100, 100).withStroke(stroke).withText(text).withStroke(stroke)
        val one = state.withoutLastMarkup()
        assertEquals(1, one.strokes.size)
        assertEquals(1, one.texts.size)
        val two = one.withoutLastMarkup()
        assertEquals(1, two.strokes.size)
        assertTrue(two.texts.isEmpty())
        val three = two.withoutLastMarkup()
        assertFalse(three.hasMarkup)
        assertEquals(three, three.withoutLastMarkup()) // nothing left to undo
    }

    @Test
    fun undoStillWorksInTheRightOrderAfterRotating() {
        val stroke = Stroke(0xFF000000, 0.01f, listOf(NormPoint(0.2f, 0.2f)))
        val text = TextItem("A", NormPoint(0.5f, 0.5f), 0xFF000000, 0.05f)
        val state = EditState(100, 100).withStroke(stroke).withText(text).rotatedClockwise()
        assertTrue(state.withoutLastMarkup().texts.isEmpty())
        assertEquals(1, state.withoutLastMarkup().strokes.size)
    }

    @Test
    fun aFreshPictureHasNoChangesAndAnyEditIsACommonChange() {
        val fresh = EditState(100, 100)
        assertFalse(fresh.hasChanges)
        assertTrue(fresh.rotatedClockwise().hasChanges)
        assertTrue(fresh.flippedHorizontally().hasChanges)
        assertTrue(fresh.copy(filter = PhotoFilter.MONO).hasChanges)
        assertTrue(fresh.copy(adjustments = Adjustments(brightness = 0.2f)).hasChanges)
        assertTrue(fresh.copy(crop = NormRect(0f, 0f, 0.5f, 0.5f)).hasChanges)
    }

    @Test
    fun theBiggestBoxOfAShapeFitsTheMiddleOfThePicture() {
        assertRect(NormRect(0.125f, 0f, 0.875f, 1f), cropToAspect(4000, 3000, 1f))
        assertRect(NormRect(0f, 0.125f, 1f, 0.875f), cropToAspect(4000, 3000, 16f / 9f))
        assertRect(NormRect.FULL, cropToAspect(4000, 3000, 4000f / 3000f))
        for (ratio in listOf(1f, 4f / 3f, 16f / 9f, 3f / 4f, 9f / 16f)) {
            assertEquals(ratio, pixelRatio(cropToAspect(4000, 3000, ratio), 4000, 3000), 0.001f)
            assertEquals(ratio, pixelRatio(cropToAspect(3000, 4000, ratio), 3000, 4000), 0.001f)
        }
    }

    @Test
    fun lockingAShapeFitsTheBoxAndOriginalMeansTheWholePicture() {
        val state = EditState(4000, 3000)
        assertEquals(1f, pixelRatio(state.withAspect(AspectChoice.SQUARE).crop, 4000, 3000), 0.001f)
        assertRect(NormRect.FULL, state.withAspect(AspectChoice.ORIGINAL).crop)
        assertNull(state.lockedRatio)
        assertEquals(1f, state.withAspect(AspectChoice.SQUARE).lockedRatio!!, tolerance)
        // After turning, "original" is no longer a fixed shape.
        assertEquals(AspectChoice.FREE, state.withAspect(AspectChoice.ORIGINAL).rotatedClockwise().aspect)
    }

    @Test
    fun draggingACornerOfAFreeBoxMovesOnlyThatCorner() {
        val moved = dragCropHandle(NormRect.FULL, CropHandle.TOP_LEFT, NormPoint(0.2f, 0.3f), 4000, 3000, null)
        assertRect(NormRect(0.2f, 0.3f, 1f, 1f), moved)
        val edge = dragCropHandle(NormRect(0.1f, 0.1f, 0.9f, 0.9f), CropHandle.RIGHT, NormPoint(0.6f, 0.95f), 4000, 3000, null)
        assertRect(NormRect(0.1f, 0.1f, 0.6f, 0.9f), edge) // an edge handle ignores the other direction
    }

    @Test
    fun aFreeBoxStaysInsideThePictureAndNeverCollapses() {
        val outside = dragCropHandle(NormRect.FULL, CropHandle.TOP_LEFT, NormPoint(-0.5f, -0.5f), 4000, 3000, null)
        assertRect(NormRect.FULL, outside)
        val box = NormRect(0.2f, 0.2f, 0.8f, 0.8f)
        val crushed = dragCropHandle(box, CropHandle.RIGHT, NormPoint(0.1f, 0.5f), 4000, 3000, null)
        assertTrue(crushed.width >= MINIMUM_CROP_FRACTION * 3000 / 4000 - tolerance)
        assertEquals(0.2f, crushed.left, tolerance)
        val flippedOver = dragCropHandle(box, CropHandle.TOP, NormPoint(0.5f, 0.99f), 4000, 3000, null)
        assertTrue(flippedOver.height >= MINIMUM_CROP_FRACTION * 3000 / 3000 - tolerance)
        assertEquals(0.8f, flippedOver.bottom, tolerance)
    }

    @Test
    fun aLockedBoxKeepsItsShapeAsACornerIsDragged() {
        val square = dragCropHandle(NormRect.FULL, CropHandle.BOTTOM_RIGHT, NormPoint(0.5f, 0.5f), 4000, 3000, 1f)
        assertRect(NormRect(0f, 0f, 0.375f, 0.5f), square)
        assertEquals(1f, pixelRatio(square, 4000, 3000), 0.001f)
    }

    @Test
    fun aLockedBoxKeepsItsShapeAndStaysInsideWhereverTheCornerGoes() {
        val ratio = 16f / 9f
        val start = cropToAspect(4000, 3000, ratio)
        val corners = listOf(CropHandle.TOP_LEFT, CropHandle.TOP_RIGHT, CropHandle.BOTTOM_LEFT, CropHandle.BOTTOM_RIGHT)
        var tries = 0
        for (corner in corners) {
            var x = -0.2f
            while (x <= 1.2f) {
                var y = -0.2f
                while (y <= 1.2f) {
                    val box = dragCropHandle(start, corner, NormPoint(x, y), 4000, 3000, ratio)
                    assertTrue("inside for $corner at $x,$y: $box", box.left >= -tolerance && box.top >= -tolerance && box.right <= 1f + tolerance && box.bottom <= 1f + tolerance)
                    assertEquals("shape for $corner at $x,$y", ratio, pixelRatio(box, 4000, 3000), 0.01f)
                    tries++
                    y += 0.1f
                }
                x += 0.1f
            }
        }
        assertTrue(tries > 100)
    }

    @Test
    fun aLockedBoxCannotBeResizedFromAnEdge() {
        val box = cropToAspect(4000, 3000, 1f)
        assertRect(box, dragCropHandle(box, CropHandle.LEFT, NormPoint(0.3f, 0.5f), 4000, 3000, 1f))
        assertRect(box, dragCropHandle(box, CropHandle.TOP, NormPoint(0.5f, 0.3f), 4000, 3000, 1f))
    }

    @Test
    fun movingTheBoxSlidesItButNeverOutOfThePicture() {
        val box = NormRect(0.2f, 0.2f, 0.6f, 0.6f)
        assertRect(NormRect(0.3f, 0.25f, 0.7f, 0.65f), moveCrop(box, 0.1f, 0.05f))
        assertRect(NormRect(0f, 0f, 0.4f, 0.4f), moveCrop(box, -0.9f, -0.9f))
        assertRect(NormRect(0.6f, 0.6f, 1f, 1f), moveCrop(box, 0.9f, 0.9f))
    }

    @Test
    fun aTouchGrabsTheNearestCornerEdgeOrTheInsideOfTheBox() {
        val box = NormRect(0.2f, 0.2f, 0.8f, 0.8f)
        val reach = 0.05f
        assertEquals(CropHandle.TOP_LEFT, cropHandleAt(box, NormPoint(0.21f, 0.19f), reach, reach))
        assertEquals(CropHandle.BOTTOM_RIGHT, cropHandleAt(box, NormPoint(0.79f, 0.81f), reach, reach))
        assertEquals(CropHandle.LEFT, cropHandleAt(box, NormPoint(0.19f, 0.5f), reach, reach))
        assertEquals(CropHandle.TOP, cropHandleAt(box, NormPoint(0.5f, 0.21f), reach, reach))
        assertEquals(CropHandle.INSIDE, cropHandleAt(box, NormPoint(0.5f, 0.5f), reach, reach))
        assertNull(cropHandleAt(box, NormPoint(0.05f, 0.05f), reach, reach))
        assertTrue(abs(box.width - 0.6f) < tolerance)
    }
}
