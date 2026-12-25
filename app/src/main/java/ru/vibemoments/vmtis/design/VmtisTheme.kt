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
    primary = Color(0xFF006D89),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD4EFF6),
    onPrimaryContainer = Color(0xFF00495C),
    secondary = Color(0xFF505C78),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFECF0F9),
    onSecondaryContainer = Color(0xFF364263),
    tertiary = Color(0xFF006B55),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCEF6E7),
    onTertiaryContainer = Color(0xFF00543F),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF191B1D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF191B1D),
    surfaceVariant = Color(0xFFE7EBF5),
    onSurfaceVariant = Color(0xFF595E62),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9FAFF),
    surfaceContainer = Color(0xFFEDEFF0),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFDDE3F0),
    outline = Color(0xFF707B90),
    outlineVariant = Color(0xFFE2E4E6),
)

val VmtisDarkColors = darkColorScheme(
    primary = Color(0xFF70D4EB),
    onPrimary = Color(0xFF003642),
    primaryContainer = Color(0xFF16444E),
    onPrimaryContainer = Color(0xFFD6F6FC),
    secondary = Color(0xFFBCC9E9),
    onSecondary = Color(0xFF1F2C45),
    secondaryContainer = Color(0xFF253149),
    onSecondaryContainer = Color(0xFFD3DFFB),
    tertiary = Color(0xFF74DEC2),
    onTertiary = Color(0xFF00382A),
    tertiaryContainer = Color(0xFF103F37),
    onTertiaryContainer = Color(0xFFA0F4D9),
    background = Color(0xFF121314),
    onBackground = Color(0xFFF1F2F3),
    surface = Color(0xFF121314),
    onSurface = Color(0xFFF1F2F3),
    surfaceVariant = Color(0xFF252D3C),
    onSurfaceVariant = Color(0xFFB5BABD),
    surfaceContainerLowest = Color(0xFF1E2022),
    surfaceContainerLow = Color(0xFF131924),
    surfaceContainer = Color(0xFF292B2D),
    surfaceContainerHigh = Color(0xFF242628),
    surfaceContainerHighest = Color(0xFF323E54),
    outline = Color(0xFF8290AA),
    outlineVariant = Color(0xFF35383A),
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
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 21.sp, lineHeight = 27.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp),
)

/** 8dp spacing scale. */
object VmtisSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val hero = 48.dp
}

@Composable
fun VmtisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialExpressiveTheme(
        colorScheme = if (darkTheme) VmtisDarkColors else VmtisLightColors,
        motionScheme = MotionScheme.expressive(),
        shapes = VmtisShapes,
        typography = VmtisTypography,
        content = content,
    )
}
