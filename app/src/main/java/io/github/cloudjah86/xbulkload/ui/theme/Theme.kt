package io.github.cloudjah86.xbulkload.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Blue = Color(0xFF0E7FC4)
private val BlueDark = Color(0xFF7CC7F2)

private val LightColors = lightColorScheme(
    primary = Blue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3ECFB),
    onPrimaryContainer = Color(0xFF06344F),
    secondary = Color(0xFF4E8AAE),
    background = Color(0xFFF7FAFC),
    surface = Color(0xFFFFFFFF)
)

private val DarkColors = darkColorScheme(
    primary = BlueDark,
    onPrimary = Color(0xFF052A40),
    primaryContainer = Color(0xFF0B4A6E),
    onPrimaryContainer = Color(0xFFCDEBFB),
    secondary = Color(0xFF9AC7DE)
)

@Composable
fun XBulkLoadTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
