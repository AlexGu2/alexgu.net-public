package com.alexgu.alexphotos

import androidx.compose.ui.graphics.Color

enum class ThemeMode(val label: String) { System("Auto"), Light("Light"), Dark("Dark") }

/** The colours the person can pick for buttons, links and highlights, each tuned for the light and the dark look. */
enum class AccentColor(val label: String, val light: Color, val dark: Color) {
    Blue("Blue", Color(0xFF007AFF), Color(0xFF0A84FF)),
    Green("Green", Color(0xFF28A745), Color(0xFF30D158)),
    Orange("Orange", Color(0xFFFF9500), Color(0xFFFF9F0A)),
    Pink("Pink", Color(0xFFFF2D55), Color(0xFFFF375F)),
    Purple("Purple", Color(0xFFAF52DE), Color(0xFFBF5AF2)),
}

/** How the person has chosen the app to look. Every value stays inside a range that keeps the app usable. */
data class Appearance(
    val mode: ThemeMode = ThemeMode.System,
    val accent: AccentColor = AccentColor.Blue,
    /** 1.0 is normal; scales all text. */
    val textScale: Float = 1f,
    /** 1.0 is normal; scales buttons, bars, icons and spacing, but not text (that has its own setting). */
    val interfaceScale: Float = 1f,
    /** How many pictures fit across the library grid when the app opens. */
    val gridColumns: Int = DEFAULT_COLUMNS,
    /** The gap between pictures, in dp. */
    val tileGapDp: Int = DEFAULT_TILE_GAP_DP,
) {
    /** The same choices pulled back inside the allowed ranges. */
    fun sanitized() = copy(
        textScale = textScale.coerceIn(MIN_SCALE, MAX_SCALE),
        interfaceScale = interfaceScale.coerceIn(MIN_SCALE, MAX_SCALE),
        gridColumns = gridColumns.coerceIn(MIN_COLUMNS, MAX_COLUMNS),
        tileGapDp = tileGapDp.coerceIn(0, MAX_TILE_GAP_DP),
    )

    /** One line of text for keeping the choices in the phone's settings. */
    fun encode(): String = listOf(mode.name, accent.name, textScale, interfaceScale, gridColumns, tileGapDp).joinToString(",")

    companion object {
        const val MIN_SCALE = 0.8f
        const val MAX_SCALE = 1.5f
        const val DEFAULT_COLUMNS = 3
        const val MIN_COLUMNS = 2
        const val MAX_COLUMNS = 6
        const val DEFAULT_TILE_GAP_DP = 2
        const val MAX_TILE_GAP_DP = 8

        /** Reads what [encode] wrote. Anything missing or unreadable falls back to the normal look. */
        fun decode(text: String?): Appearance {
            val parts = text?.split(',') ?: return Appearance()
            if (parts.size != 6) return Appearance()
            return Appearance(
                mode = ThemeMode.entries.firstOrNull { it.name == parts[0] } ?: ThemeMode.System,
                accent = AccentColor.entries.firstOrNull { it.name == parts[1] } ?: AccentColor.Blue,
                textScale = parts[2].toFloatOrNull() ?: 1f,
                interfaceScale = parts[3].toFloatOrNull() ?: 1f,
                gridColumns = parts[4].toIntOrNull() ?: DEFAULT_COLUMNS,
                tileGapDp = parts[5].toIntOrNull() ?: DEFAULT_TILE_GAP_DP,
            ).sanitized()
        }
    }
}

/** The screen density and font scale to give the app: [Appearance.interfaceScale] makes everything bigger, and the text is corrected so only [Appearance.textScale] changes it. */
fun scaledDensity(baseDensity: Float, baseFontScale: Float, appearance: Appearance): Pair<Float, Float> {
    val density = baseDensity * appearance.interfaceScale
    return density to baseFontScale * appearance.textScale / appearance.interfaceScale
}
