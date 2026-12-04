package dz.souq.compare.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Green = Color(0xFF006233)
private val GreenLight = Color(0xFF6FD99A)
private val Red = Color(0xFFD21034)

private val LightColors = lightColorScheme(
    primary = Green,
    onPrimary = Color.White,
    secondary = Red,
    onSecondary = Color.White,
    primaryContainer = Color(0xFFCFF0DC),
    onPrimaryContainer = Color(0xFF00210E),
)

private val DarkColors = darkColorScheme(
    primary = GreenLight,
    onPrimary = Color(0xFF00391B),
    secondary = Color(0xFFFFB3B4),
    primaryContainer = Color(0xFF00522A),
    onPrimaryContainer = Color(0xFFCFF0DC),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
