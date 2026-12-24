package dev.openrplayer.mobile.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object OpenRPlayerColors {
    val BgCanvas = Color(0xFF111010)
    val BgElevated = Color(0xFF1A1817)
    val BgSurface = Color(0xFF1C1917)
    val BgCardRow = Color(0xFF171514)
    val BgChip = Color(0xFF262322)
    val BorderSubtle = Color(0x1AFFFFFF)
    val BorderRim = Color(0x24FFFFFF)
    val AccentPrimary = Color(0xFFF97316)
    val AccentHighlight = Color(0xFFFBBF24)
    val AccentDeep = Color(0xFFEA580C)
    val AccentContainer = Color(0x1FF97316)
    val TextPrimary = Color(0xFFFAFAFA)
    val TextSecondary = Color(0xFFA1A1AA)
    val ScrimTop = Color(0xAD000000)
    val ScrimBottom = Color(0xB8000000)
    val HudGlass = Color(0x94111010)
    val HudBorder = Color(0x26FFFFFF)
    val TrackInactive = Color(0x4DFFFFFF)
    val TrackBuffered = Color(0x80FFFFFF)
    val LiveDot = Color(0xFFEF4444)
    val DangerText = Color(0xFFF87171)
}

internal val TabularNumStyle = TextStyle(fontFeatureSettings = "tnum")

private val CinemaDarkColorScheme = darkColorScheme(
    primary = OpenRPlayerColors.AccentPrimary,
    onPrimary = OpenRPlayerColors.BgCanvas,
    primaryContainer = OpenRPlayerColors.AccentContainer,
    onPrimaryContainer = OpenRPlayerColors.TextPrimary,
    secondary = OpenRPlayerColors.AccentHighlight,
    onSecondary = OpenRPlayerColors.BgCanvas,
    background = OpenRPlayerColors.BgCanvas,
    onBackground = OpenRPlayerColors.TextPrimary,
    surface = OpenRPlayerColors.BgCanvas,
    onSurface = OpenRPlayerColors.TextPrimary,
    surfaceVariant = OpenRPlayerColors.BgSurface,
    onSurfaceVariant = OpenRPlayerColors.TextSecondary,
    surfaceContainerLowest = OpenRPlayerColors.BgCanvas,
    surfaceContainerLow = OpenRPlayerColors.BgCardRow,
    surfaceContainer = OpenRPlayerColors.BgElevated,
    surfaceContainerHigh = OpenRPlayerColors.BgSurface,
    surfaceContainerHighest = OpenRPlayerColors.BgChip,
    outline = OpenRPlayerColors.BorderRim,
    outlineVariant = OpenRPlayerColors.BorderSubtle,
    error = OpenRPlayerColors.DangerText,
    onError = OpenRPlayerColors.BgCanvas,
)

private val OpenRPlayerTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.36).sp,
        color = OpenRPlayerColors.TextPrimary,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = OpenRPlayerColors.TextPrimary,
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = OpenRPlayerColors.TextSecondary,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        color = OpenRPlayerColors.TextPrimary,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        color = OpenRPlayerColors.TextSecondary,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
        color = OpenRPlayerColors.TextPrimary,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.66.sp,
        color = OpenRPlayerColors.TextSecondary,
    ),
)

@Composable
fun OpenRPlayerTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = CinemaDarkColorScheme,
    typography = OpenRPlayerTypography,
    content = content,
)
