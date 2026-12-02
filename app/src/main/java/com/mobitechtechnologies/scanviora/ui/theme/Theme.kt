package com.mobitechtechnologies.scanviora.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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

// Scanviora palette: Lagoon teal (trust, paper-on-water calm) + Saffron scan beam.
val Lagoon = Color(0xFF0F6E73)
val LagoonDeep = Color(0xFF0A4C50)
val LagoonMist = Color(0xFFCFEDEA)
val Saffron = Color(0xFFF4A63A)
val Coral = Color(0xFFE2604B)
val Paper = Color(0xFFFBF8F3)
val Ink = Color(0xFF1B2426)

private val Light = lightColorScheme(
    primary = Lagoon, onPrimary = Color.White, primaryContainer = LagoonMist, onPrimaryContainer = LagoonDeep,
    secondary = Saffron, onSecondary = Ink, secondaryContainer = Color(0xFFFFE3BC), onSecondaryContainer = Color(0xFF4A2D00),
    tertiary = Coral, onTertiary = Color.White,
    background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink,
    surfaceVariant = Color(0xFFEDE7DD), onSurfaceVariant = Color(0xFF4D4A44),
    surfaceContainer = Color(0xFFF4EFE7), surfaceContainerHigh = Color(0xFFEEE8DF), surfaceContainerLow = Color(0xFFF8F4EE),
    outline = Color(0xFF8A847A),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7DD3CC), onPrimary = Color(0xFF003734), primaryContainer = LagoonDeep, onPrimaryContainer = LagoonMist,
    secondary = Saffron, onSecondary = Ink, tertiary = Color(0xFFFFB4A6),
    background = Color(0xFF101617), onBackground = Color(0xFFE2E6E4), surface = Color(0xFF101617), onSurface = Color(0xFFE2E6E4),
    surfaceVariant = Color(0xFF2A3233), onSurfaceVariant = Color(0xFFBFC8C7),
    surfaceContainer = Color(0xFF1A2122), surfaceContainerHigh = Color(0xFF232B2C), surfaceContainerLow = Color(0xFF151B1C),
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 0.2.sp),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp),
)

@Composable
fun ScanvioraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
