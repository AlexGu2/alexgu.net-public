package com.alexgu.alexphotos

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMathTest {
    private val tolerance = 0.01f

    @Test
    fun noAdjustmentsAndNoFilterLeaveEveryColourAlone() {
        val recipe = ColorMath.forEdit(Adjustments(), PhotoFilter.NONE)
        assertArrayEquals(ColorMath.IDENTITY, recipe, 0f)
        val (r, g, b) = ColorMath.apply(recipe, 200f, 100f, 30f)
        assertEquals(200f, r, tolerance)
        assertEquals(100f, g, tolerance)
        assertEquals(30f, b, tolerance)
    }

    @Test
    fun zeroSaturationTurnsAnyColourGreyKeepingItsBrightness() {
        val (r, g, b) = ColorMath.apply(ColorMath.saturation(0f), 220f, 40f, 90f)
        assertEquals(r, g, tolerance)
        assertEquals(g, b, tolerance)
        assertEquals(0.213f * 220f + 0.715f * 40f + 0.072f * 90f, r, tolerance)
    }

    @Test
    fun fullSaturationChangesNothingAndMoreMakesColoursStrongerThanGrey() {
        val (r, g, b) = ColorMath.apply(ColorMath.saturation(1f), 220f, 40f, 90f)
        assertEquals(220f, r, tolerance)
        assertEquals(40f, g, tolerance)
        assertEquals(90f, b, tolerance)
        val (redMore, _, _) = ColorMath.apply(ColorMath.saturation(1.5f), 220f, 40f, 90f)
        assertTrue(redMore > 220f)
    }

    @Test
    fun brighteningAddsLightAndNeverGoesPastWhiteOrBelowBlack() {
        val (r, g, b) = ColorMath.apply(ColorMath.brightness(30f), 100f, 100f, 100f)
        assertEquals(130f, r, tolerance)
        assertEquals(130f, g, tolerance)
        assertEquals(130f, b, tolerance)
        assertEquals(255f, ColorMath.apply(ColorMath.brightness(80f), 250f, 0f, 0f).first, tolerance)
        assertEquals(0f, ColorMath.apply(ColorMath.brightness(-80f), 20f, 0f, 0f).first, tolerance)
    }

    @Test
    fun contrastPushesLightAndDarkApartAroundMiddleGrey() {
        val stronger = ColorMath.contrast(1.5f)
        assertEquals(127.5f, ColorMath.apply(stronger, 127.5f, 127.5f, 127.5f).first, tolerance)
        assertTrue(ColorMath.apply(stronger, 180f, 180f, 180f).first > 180f)
        assertTrue(ColorMath.apply(stronger, 80f, 80f, 80f).first < 80f)
        val softer = ColorMath.contrast(0.5f)
        assertTrue(ColorMath.apply(softer, 180f, 180f, 180f).first < 180f)
        assertArrayEquals(ColorMath.IDENTITY, ColorMath.contrast(1f), tolerance)
    }

    @Test
    fun theSlidersReachTheirEndsWithoutBreaking() {
        for (value in listOf(-1f, 1f)) {
            for (adjustments in listOf(Adjustments(brightness = value), Adjustments(contrast = value), Adjustments(saturation = value))) {
                val (r, g, b) = ColorMath.apply(ColorMath.forEdit(adjustments, PhotoFilter.NONE), 120f, 60f, 200f)
                assertTrue(r in 0f..255f && g in 0f..255f && b in 0f..255f)
            }
        }
        // Fully desaturated is grey.
        val (r, g, b) = ColorMath.apply(ColorMath.forEdit(Adjustments(saturation = -1f), PhotoFilter.NONE), 120f, 60f, 200f)
        assertEquals(r, g, tolerance)
        assertEquals(g, b, tolerance)
    }

    @Test
    fun combiningDoesTheFirstRecipeThenTheSecond() {
        val first = ColorMath.saturation(0.6f)
        val second = ColorMath.brightness(20f)
        val (r, g, b) = ColorMath.apply(ColorMath.then(first, second), 140f, 90f, 60f)
        val (r1, g1, b1) = ColorMath.apply(first, 140f, 90f, 60f)
        val (r2, g2, b2) = ColorMath.apply(second, r1, g1, b1)
        assertEquals(r2, r, tolerance)
        assertEquals(g2, g, tolerance)
        assertEquals(b2, b, tolerance)
    }

    @Test
    fun theOrderOfCombiningMatters() {
        val a = ColorMath.then(ColorMath.brightness(40f), ColorMath.contrast(1.5f))
        val b = ColorMath.then(ColorMath.contrast(1.5f), ColorMath.brightness(40f))
        assertTrue(ColorMath.apply(a, 100f, 100f, 100f).first != ColorMath.apply(b, 100f, 100f, 100f).first)
    }

    @Test
    fun monoMakesGreySepiaMakesBrownAndTheOthersChangeTheLook() {
        val (mr, mg, mb) = ColorMath.apply(ColorMath.forFilter(PhotoFilter.MONO), 200f, 50f, 120f)
        assertEquals(mr, mg, tolerance)
        assertEquals(mg, mb, tolerance)

        val (sr, sg, sb) = ColorMath.apply(ColorMath.forFilter(PhotoFilter.SEPIA), 128f, 128f, 128f)
        assertTrue(sr > sg && sg > sb)

        val (wr, _, wb) = ColorMath.apply(ColorMath.forFilter(PhotoFilter.WARM), 128f, 128f, 128f)
        assertTrue(wr > 128f && wb < 128f)
        val (cr, _, cb) = ColorMath.apply(ColorMath.forFilter(PhotoFilter.COOL), 128f, 128f, 128f)
        assertTrue(cr < 128f && cb > 128f)

        val faded = ColorMath.apply(ColorMath.forFilter(PhotoFilter.FADE), 0f, 0f, 0f).first
        assertTrue("blacks are lifted", faded > 0f)
        val vividRed = ColorMath.apply(ColorMath.forFilter(PhotoFilter.VIVID), 200f, 100f, 100f).first
        assertTrue(vividRed > 200f)
    }

    @Test
    fun everyFilterKeepsColoursInRangeAndOnlyNoneIsTheIdentity() {
        for (filter in PhotoFilter.entries) {
            val recipe = ColorMath.forFilter(filter)
            assertEquals(20, recipe.size)
            val (r, g, b) = ColorMath.apply(recipe, 255f, 255f, 255f)
            assertTrue(r in 0f..255f && g in 0f..255f && b in 0f..255f)
            assertEquals(filter == PhotoFilter.NONE, recipe.contentEquals(ColorMath.IDENTITY))
        }
    }
}
