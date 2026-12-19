package com.alexgu.alexphotos

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** The colours of Apple's Photos app, in its light and dark looks. */
data class IosColors(
    val background: Color,
    val label: Color,
    val secondaryLabel: Color,
    val separator: Color,
    val blue: Color,
    /** The slightly see-through bars at the top and bottom of the screen. */
    val bar: Color,
    val tilePlaceholder: Color,
    /** The pale grey behind grouped lists such as the Backup tab. */
    val groupedBackground: Color,
    val card: Color,
    val segmentedTrack: Color,
    val segmentedSelected: Color,
    val red: Color,
    val green: Color,
)

private val LightIos = IosColors(
    background = Color(0xFFFFFFFF),
    label = Color(0xFF000000),
    secondaryLabel = Color(0xFF8E8E93),
    separator = Color(0xFFD1D1D6),
    blue = Color(0xFF007AFF),
    bar = Color(0xF7F9F9F9),
    tilePlaceholder = Color(0xFFE5E5EA),
    groupedBackground = Color(0xFFF2F2F7),
    card = Color(0xFFFFFFFF),
    segmentedTrack = Color(0xE6E3E3E8),
    segmentedSelected = Color(0xFFFFFFFF),
    red = Color(0xFFFF3B30),
    green = Color(0xFF34C759),
)

private val DarkIos = IosColors(
    background = Color(0xFF000000),
    label = Color(0xFFFFFFFF),
    secondaryLabel = Color(0xFF8E8E93),
    separator = Color(0xFF38383A),
    blue = Color(0xFF0A84FF),
    bar = Color(0xF71D1D1F),
    tilePlaceholder = Color(0xFF1C1C1E),
    groupedBackground = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    segmentedTrack = Color(0xE61C1C1E),
    segmentedSelected = Color(0xFF636366),
    red = Color(0xFFFF453A),
    green = Color(0xFF30D158),
)

val LocalIosColors = staticCompositionLocalOf { LightIos }
val LocalAppearance = staticCompositionLocalOf { Appearance() }

/** Shorthand so screens can write `ios.blue` instead of looking the colours up each time. */
val ios: IosColors
    @Composable get() = LocalIosColors.current

@Composable
fun IosTheme(appearance: Appearance = Appearance(), content: @Composable () -> Unit) {
    val dark = when (appearance.mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val colors = (if (dark) DarkIos else LightIos).copy(blue = if (dark) appearance.accent.dark else appearance.accent.light)
    val scheme = if (dark) {
        darkColorScheme(primary = colors.blue, background = colors.background, surface = colors.background, onSurface = colors.label, onBackground = colors.label)
    } else {
        lightColorScheme(primary = colors.blue, background = colors.background, surface = colors.background, onSurface = colors.label, onBackground = colors.label)
    }
    val base = LocalDensity.current
    val (density, fontScale) = scaledDensity(base.density, base.fontScale, appearance)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalIosColors provides colors,
            LocalAppearance provides appearance,
            LocalDensity provides Density(density, fontScale),
            content = content,
        )
    }
}
