package com.thatboringcoder.twosync.ui

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Gemini / ChatGPT-inspired OLED Obsidian palette
val ObsidianBg = Color(0xFF07090F)
val ObsidianSurface = Color(0xFF101420)
val ObsidianSurfaceHigh = Color(0xFF171C2C)
val ObsidianSurfacePressed = Color(0xFF1F263B)
val ObsidianBorder = Color(0xFF232B42)
val ObsidianBorderSubtle = Color(0xFF1B2235)

val GeminiBlue = Color(0xFF7EA8FF)
val GeminiViolet = Color(0xFFC084FC)
val GeminiCyan = Color(0xFF38BDF8)
val GeminiRose = Color(0xFFFB7185)
val EmeraldOk = Color(0xFF34D399)
val AmberWarn = Color(0xFFFBBF24)
val CoralErr = Color(0xFFF87171)
val MutedText = Color(0xFF8F99B2)
val SubtleText = Color(0xFF636D87)

val AuroraGradient = Brush.linearGradient(
    colors = listOf(
        Color(0xFF38BDF8),
        Color(0xFF7EA8FF),
        Color(0xFFC084FC)
    )
)

val AuroraBorderGradient = Brush.linearGradient(
    colors = listOf(
        Color(0xFF38BDF8).copy(alpha = 0.45f),
        Color(0xFF7EA8FF).copy(alpha = 0.35f),
        Color(0xFFC084FC).copy(alpha = 0.45f)
    )
)

private val TwoSyncDarkScheme = darkColorScheme(
    primary = GeminiBlue,
    onPrimary = Color(0xFF06152D),
    primaryContainer = Color(0xFF1B2B4B),
    onPrimaryContainer = Color(0xFFD8E6FF),
    secondary = GeminiViolet,
    onSecondary = Color(0xFF240C3B),
    secondaryContainer = Color(0xFF311F48),
    onSecondaryContainer = Color(0xFFF2DEFF),
    tertiary = GeminiCyan,
    background = ObsidianBg,
    onBackground = Color(0xFFF1F4FC),
    surface = ObsidianSurface,
    onSurface = Color(0xFFF1F4FC),
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = MutedText,
    outline = ObsidianBorder,
    error = CoralErr
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = (-0.6).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = (-0.4).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        letterSpacing = (-0.2).sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 0.3.sp
    )
)

@Composable
fun TwoSyncTheme(
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val scheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context).copy(
            background = ObsidianBg,
            surface = ObsidianSurface,
            surfaceVariant = ObsidianSurfaceHigh
        )
    } else {
        TwoSyncDarkScheme
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = AppTypography,
        content = content
    )
}
