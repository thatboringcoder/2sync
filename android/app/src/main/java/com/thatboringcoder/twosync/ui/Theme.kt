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

// Warm graphite surfaces and a single orange accent.
val CanvasBg = Color(0xFF151514)
val Panel = Color(0xFF201F1D)
val Raised = Color(0xFF2B2A27)
val Rule = Color(0xFF393834)
val Paper = Color(0xFFFFF6E7)
val Tangerine = Color(0xFFFF9369)
val EmeraldOk = Color(0xFFA8D9AB)
val AmberWarn = Color(0xFFF2C679)
val CoralErr = Color(0xFFFF998E)
val MutedText = Color(0xFFBDB9B1)
val SubtleText = Color(0xFFA8A399)

private val TwoSyncDarkScheme = darkColorScheme(
    primary = Tangerine,
    onPrimary = CanvasBg,
    primaryContainer = Color(0xFF64331F),
    onPrimaryContainer = Paper,
    secondary = Tangerine,
    onSecondary = CanvasBg,
    secondaryContainer = Color(0xFF533122),
    onSecondaryContainer = Paper,
    background = CanvasBg,
    onBackground = Paper,
    surface = Panel,
    onSurface = Paper,
    surfaceVariant = Raised,
    onSurfaceVariant = MutedText,
    surfaceContainer = Raised,
    outline = SubtleText,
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
            background = CanvasBg,
            surface = Panel,
            surfaceVariant = Raised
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
