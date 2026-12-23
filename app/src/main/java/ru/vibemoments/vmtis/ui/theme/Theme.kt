package ru.vibemoments.vmtis.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Indigo = Color(0xFF4F46E5)
private val IndigoLight = Color(0xFFA5B4FC)

private val LightColors = lightColorScheme(
    primary = Indigo,
    secondary = Color(0xFF6366F1),
    tertiary = Color(0xFF0EA5E9),
)

private val DarkColors = darkColorScheme(
    primary = IndigoLight,
    secondary = Color(0xFF818CF8),
    tertiary = Color(0xFF38BDF8),
)

@Composable
fun VmtisTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
