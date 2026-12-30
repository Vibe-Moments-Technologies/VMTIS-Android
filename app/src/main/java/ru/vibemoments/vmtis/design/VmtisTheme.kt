package ru.vibemoments.vmtis.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val VmtisLightColors = lightColorScheme(
    primary = Color(0xFF1A5EBE),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD8E6FF),
    onPrimaryContainer = Color(0xFF103D7B),
    secondary = Color(0xFF4C5F7B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE7EDF8),
    onSecondaryContainer = Color(0xFF273854),
    tertiary = Color(0xFF00745E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD4F5EB),
    onTertiaryContainer = Color(0xFF005342),
    background = Color(0xFFF3F5F9),
    onBackground = Color(0xFF151C28),
    surface = Color(0xFFF3F5F9),
    onSurface = Color(0xFF151C28),
    surfaceVariant = Color(0xFFE7EBF2),
    onSurfaceVariant = Color(0xFF525F72),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9FAFD),
    surfaceContainer = Color(0xFFE6EBF3),
    surfaceContainerHigh = Color(0xFFDFE6EF),
    surfaceContainerHighest = Color(0xFFDAE1EE),
    outline = Color(0xFF717C8C),
    outlineVariant = Color(0xFFDDE3EC),
)

val VmtisDarkColors = darkColorScheme(
    primary = Color(0xFFA8C9FF),
    onPrimary = Color(0xFF002F64),
    primaryContainer = Color(0xFF203F6B),
    onPrimaryContainer = Color(0xFFD8E8FF),
    secondary = Color(0xFFB9C9E0),
    onSecondary = Color(0xFF203049),
    secondaryContainer = Color(0xFF29384D),
    onSecondaryContainer = Color(0xFFDCE7FA),
    tertiary = Color(0xFF78DDC4),
    onTertiary = Color(0xFF00382A),
    tertiaryContainer = Color(0xFF123E35),
    onTertiaryContainer = Color(0xFFB1F5E3),
    background = Color(0xFF101318),
    onBackground = Color(0xFFF0F3FA),
    surface = Color(0xFF101318),
    onSurface = Color(0xFFF0F3FA),
    surfaceVariant = Color(0xFF242B36),
    onSurfaceVariant = Color(0xFFB2BDCD),
    surfaceContainerLowest = Color(0xFF1C212A),
    surfaceContainerLow = Color(0xFF191F28),
    surfaceContainer = Color(0xFF292F3A),
    surfaceContainerHigh = Color(0xFF2A3340),
    surfaceContainerHighest = Color(0xFF343E4E),
    outline = Color(0xFF8996A7),
    outlineVariant = Color(0xFF303A47),
)

/** Moderate shape scale for cards, controls and sheets. */
val VmtisShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    largeIncreased = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    extraLargeIncreased = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
    extraExtraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
)

/** 5 contrasted voices + emphasized labels for clear hierarchy. */
val VmtisTypography = Typography(
    displayLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-1).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 27.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 23.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp),
)

@Composable
fun VmtisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        val insets = androidx.core.view.WindowCompat.getInsetsController(window, view)
        insets.isAppearanceLightStatusBars = !darkTheme
        insets.isAppearanceLightNavigationBars = !darkTheme
    }
    MaterialExpressiveTheme(
        colorScheme = if (darkTheme) VmtisDarkColors else VmtisLightColors,
        motionScheme = MotionScheme.expressive(),
        shapes = VmtisShapes,
        typography = VmtisTypography,
        content = content,
    )
}
