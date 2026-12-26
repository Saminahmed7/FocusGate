package com.focusgate.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object FocusColors {
    val Background = Color(0xFF0B0E14)
    val GateBackground = Color(0xFF070A0F)
    val Surface = Color(0xFF131823)
    val SurfaceElevated = Color(0xFF1B2231)
    val SurfaceBorder = Color(0xFF263044)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    val Emerald = Color(0xFF34D399)
    val EmeraldDim = Color(0xFF0F2D24)
    val Amber = Color(0xFFFBBF24)
    val AmberDim = Color(0xFF33260B)
    val Coral = Color(0xFFF87171)
    val CoralDim = Color(0xFF381619)
    val Sky = Color(0xFF38BDF8)
    val SkyDim = Color(0xFF0E293B)
    val Indigo = Color(0xFF818CF8)
    val IndigoDim = Color(0xFF1D2040)
}

private val FocusDarkColorScheme = darkColorScheme(
    primary = FocusColors.Emerald,
    onPrimary = Color(0xFF042218),
    primaryContainer = FocusColors.EmeraldDim,
    onPrimaryContainer = FocusColors.Emerald,
    secondary = FocusColors.Indigo,
    onSecondary = Color(0xFF0D0F26),
    secondaryContainer = FocusColors.IndigoDim,
    onSecondaryContainer = FocusColors.Indigo,
    tertiary = FocusColors.Sky,
    background = FocusColors.Background,
    onBackground = FocusColors.TextPrimary,
    surface = FocusColors.Surface,
    onSurface = FocusColors.TextPrimary,
    surfaceVariant = FocusColors.SurfaceElevated,
    onSurfaceVariant = FocusColors.TextSecondary,
    error = FocusColors.Coral,
    onError = Color(0xFF2B080A),
    outline = FocusColors.SurfaceBorder
)

private val FocusTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun FocusGateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FocusDarkColorScheme,
        typography = FocusTypography,
        content = content
    )
}
