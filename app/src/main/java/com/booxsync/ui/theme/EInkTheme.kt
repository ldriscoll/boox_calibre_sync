package com.booxsync.ui.theme

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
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
 * Uses pure white backgrounds, crisp black text, distinct borders, and readable accents
 * that remain legible on color e-ink without muddy gray gradients.
 */
object EInkColors {
    val Background = Color(0xFFFFFFFF)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceMuted = Color(0xFFF2F2F2)
    val DisabledBg = Color(0xFFE6E6E6)
    val DisabledText = Color(0xFF555555)
    val InkBlack = Color(0xFF000000)
    val InkSecondary = Color(0xFF333333)
    val Border = Color(0xFF222222)
    val BorderLight = Color(0xFF888888)
    val AccentNavy = Color(0xFF1E5B88)
    val SuccessGreen = Color(0xFF1E7A44)
    val SuccessBg = Color(0xFFE8F5E9)
    val WarningAmber = Color(0xFF8A5A00)
    val WarningBg = Color(0xFFFFF8E1)
    val ErrorRed = Color(0xFF9E1B1B)
    val ErrorBg = Color(0xFFFFEBEE)
}

@Composable
fun eInkPrimaryButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = EInkColors.AccentNavy,
    contentColor = Color.White,
    disabledContainerColor = EInkColors.DisabledBg,
    disabledContentColor = EInkColors.DisabledText
)

@Composable
fun eInkSuccessButtonColors(): ButtonColors = ButtonDefaults.buttonColors(
    containerColor = EInkColors.SuccessGreen,
    contentColor = Color.White,
    disabledContainerColor = EInkColors.DisabledBg,
    disabledContentColor = EInkColors.DisabledText
)

@Composable
fun eInkOutlinedButtonColors(): ButtonColors = ButtonDefaults.outlinedButtonColors(
    containerColor = EInkColors.Surface,
    contentColor = EInkColors.InkBlack,
    disabledContainerColor = EInkColors.SurfaceMuted,
    disabledContentColor = EInkColors.DisabledText
)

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

// Note: Keep TextStyle.color as Color.Unspecified so Material3 LocalContentColor
// (e.g. Color.White inside dark buttons) propagates properly instead of forcing black text.
private val EInkTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 17.sp,
        lineHeight = 23.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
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
