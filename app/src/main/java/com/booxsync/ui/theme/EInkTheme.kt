package com.booxsync.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * High-contrast, e-ink friendly color palette designed for the Boox Go Color 7 (Kaleido 3).
 * Uses pure white backgrounds, crisp black text, distinct borders, and saturated accents
 * that remain legible on color e-ink without muddy gray gradients.
 */
object EInkColors {
    val Background = Color(0xFFFFFFFF)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceMuted = Color(0xFFF4F4F4)
    val InkBlack = Color(0xFF000000)
    val InkSecondary = Color(0xFF333333)
    val Border = Color(0xFF222222)
    val BorderLight = Color(0xFF888888)
    val AccentNavy = Color(0xFF154360)
    val SuccessGreen = Color(0xFF145A32)
    val SuccessBg = Color(0xFFE8F5E9)
    val WarningAmber = Color(0xFF7D5200)
    val WarningBg = Color(0xFFFFF8E1)
    val ErrorRed = Color(0xFF8E1616)
    val ErrorBg = Color(0xFFFFEBEE)
}

private val EInkColorScheme = lightColorScheme(
    primary = EInkColors.AccentNavy,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6EAF8),
    onPrimaryContainer = EInkColors.InkBlack,
    secondary = EInkColors.InkSecondary,
    onSecondary = Color.White,
    background = EInkColors.Background,
    onBackground = EInkColors.InkBlack,
    surface = EInkColors.Surface,
    onSurface = EInkColors.InkBlack,
    surfaceVariant = EInkColors.SurfaceMuted,
    onSurfaceVariant = EInkColors.InkSecondary,
    outline = EInkColors.Border,
    outlineVariant = EInkColors.BorderLight,
    error = EInkColors.ErrorRed,
    onError = Color.White
)

private val EInkTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        color = EInkColors.InkBlack
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
        lineHeight = 23.sp,
        color = EInkColors.InkBlack
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = EInkColors.InkBlack
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = EInkColors.InkSecondary
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun BooxSyncTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EInkColorScheme,
        typography = EInkTypography,
        content = content
    )
}
