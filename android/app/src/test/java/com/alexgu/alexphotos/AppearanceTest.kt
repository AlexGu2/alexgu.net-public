package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceTest {
    @Test
    fun nothingSavedMeansTheNormalLook() {
        assertEquals(Appearance(), Appearance.decode(null))
        assertEquals(Appearance(), Appearance.decode(""))
        assertEquals(Appearance(), Appearance.decode("this is not a saved look"))
    }

    @Test
    fun chosenLookSurvivesBeingSavedAndReadBack() {
        val chosen = Appearance(ThemeMode.Dark, AccentColor.Purple, textScale = 1.3f, interfaceScale = 0.9f, gridColumns = 5, tileGapDp = 4)
        assertEquals(chosen, Appearance.decode(chosen.encode()))
    }

    @Test
    fun valuesOutsideTheAllowedRangesAreBroughtBackInside() {
        val wild = Appearance(textScale = 9f, interfaceScale = 0.1f, gridColumns = 40, tileGapDp = -3).sanitized()
        assertEquals(Appearance.MAX_SCALE, wild.textScale)
        assertEquals(Appearance.MIN_SCALE, wild.interfaceScale)
        assertEquals(Appearance.MAX_COLUMNS, wild.gridColumns)
        assertEquals(0, wild.tileGapDp)
    }

    @Test
    fun aSavedLookWithAnOutOfRangeNumberIsStillUsable() {
        val decoded = Appearance.decode("Light,Blue,9.0,1.0,3,2")
        assertEquals(Appearance.MAX_SCALE, decoded.textScale)
    }

    @Test
    fun biggerInterfaceMakesDpLargerButLeavesTextAtItsOwnSetting() {
        val (density, fontScale) = scaledDensity(baseDensity = 2.5f, baseFontScale = 1f, Appearance(interfaceScale = 1.25f, textScale = 1f))
        assertEquals(2.5f * 1.25f, density, 0.0001f)
        assertEquals(2.5f, density * fontScale, 0.0001f) // pixels per sp: unchanged
    }

    @Test
    fun biggerTextScalesTextWithoutTouchingTheInterface() {
        val (density, fontScale) = scaledDensity(baseDensity = 2.5f, baseFontScale = 1f, Appearance(textScale = 1.4f))
        assertEquals(2.5f, density, 0.0001f)
        assertEquals(2.5f * 1.4f, density * fontScale, 0.0001f)
    }
}
