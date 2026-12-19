package com.alexgu.alexfocus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colours of the app, in the iPhone Settings style used by the photo library and the website. */
@Immutable
class FocusColors(
    val background: Color,
    val card: Color,
    val field: Color,
    val label: Color,
    val secondary: Color,
    val blue: Color,
    val red: Color,
    val separator: Color,
    val good: Color,
)

private val DarkColors = FocusColors(
    background = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    field = Color(0xFF2C2C2E),
    label = Color(0xFFFFFFFF),
    secondary = Color(0xFF9A9AA0),
    blue = Color(0xFF0A84FF),
    red = Color(0xFFFF6961),
    separator = Color(0xFF38383A),
    good = Color(0xFF4CD080),
)

private val LightColors = FocusColors(
    background = Color(0xFFF2F2F7),
    card = Color(0xFFFFFFFF),
    field = Color(0xFFECECF0),
    label = Color(0xFF000000),
    secondary = Color(0xFF6B6B70),
    blue = Color(0xFF007AFF),
    red = Color(0xFFD9322B),
    separator = Color(0xFFD8D8DC),
    good = Color(0xFF1F9D55),
)

private val LocalFocusColors = staticCompositionLocalOf { DarkColors }

val colors: FocusColors
    @Composable get() = LocalFocusColors.current

@Composable
fun AlexFocusTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val palette = if (dark) DarkColors else LightColors
    val scheme = if (dark) {
        darkColorScheme(primary = palette.blue, background = palette.background, surface = palette.card, onSurface = palette.label)
    } else {
        lightColorScheme(primary = palette.blue, background = palette.background, surface = palette.card, onSurface = palette.label)
    }
    CompositionLocalProvider(LocalFocusColors provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** A rounded card with a small heading, like a group in iPhone Settings. */
@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.card, RoundedCornerShape(20.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title.uppercase(), color = colors.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
        content()
    }
}

@Composable
fun BigNumber(text: String) {
    Text(text, color = colors.label, fontSize = 48.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
}

@Composable
fun Secondary(text: String, modifier: Modifier = Modifier) {
    Text(text, color = colors.secondary, fontSize = 14.sp, lineHeight = 19.sp, modifier = modifier)
}

@Composable
fun ErrorLine(text: String) {
    if (text.isNotEmpty()) Text(text, color = colors.red, fontSize = 14.sp)
}

@Composable
fun FilledButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colors.field, contentColor = colors.blue),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TextLink(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text,
        color = color,
        fontSize = 16.sp,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
    )
}

@Composable
fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, color = colors.secondary) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = visualTransformation,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.field,
            unfocusedContainerColor = colors.field,
            focusedTextColor = colors.label,
            unfocusedTextColor = colors.label,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = colors.blue,
        ),
    )
}
