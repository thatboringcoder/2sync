package com.thatboringcoder.twosync.ui

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Gemini / ChatGPT inspired deep obsidian palette with luminous indigo &violet accents
val ObsidianBg = Color(0xFF0B0D13)
val ObsidianSurface = Color(0xFF131722)
val ObsidianSurfaceHigh = Color(0xFF1B2030)
val ObsidianBorder = Color(0xFF262D42)
val GeminiBlue = Color(0xFF7CACF8)
val GeminiViolet = Color(0xFFC58AF9)
val GeminiMint = Color(0xFF5CE1E6)
val EmeraldOk = Color(0xFF34D399)
val AmberWarn = Color(0xFFFBBF24)
val CoralErr = Color(0xFFF87171)
val MutedText = Color(0xFF949DB5)

private val TwoSyncDarkScheme = darkColorScheme(
    primary = GeminiBlue,
    onPrimary = Color(0xFF06152D),
    primaryContainer = Color(0xFF1D2C4D),
    onPrimaryContainer = Color(0xFFD7E6FF),
    secondary = GeminiViolet,
    onSecondary = Color(0xFF240C3B),
    secondaryContainer = Color(0xFF33204B),
    onSecondaryContainer = Color(0xFFF0DBFF),
    tertiary = GeminiMint,
    background = ObsidianBg,
    onBackground = Color(0xFFECEFF8),
    surface = ObsidianSurface,
    onSurface = Color(0xFFECEFF8),
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = MutedText,
    outline = ObsidianBorder,
    error = CoralErr
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = (-0.5).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        letterSpacing = (-0.2).sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp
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
            surface = ObsidianSurface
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
