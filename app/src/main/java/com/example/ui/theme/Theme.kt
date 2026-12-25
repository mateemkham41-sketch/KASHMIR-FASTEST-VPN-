package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

object AeroColors {
    val Bg = ObsidianBg
    val SurfaceCard = ObsidianSurface
    val SurfaceCardHigh = ObsidianSurfaceHigh
    val SurfaceOverlay = ObsidianSurfaceOverlay
    val RimBorder = ObsidianSurfaceBorder
    val Cyan = CyanElectric
    val CyanDeep = com.example.ui.theme.CyanDeep
    val Emerald = EmeraldProtected
    val EmeraldSoft = com.example.ui.theme.EmeraldSoft
    val GoldAccent = KashmirGold
    val Amber = AmberWarn
    val Coral = CoralError
    val TextPrimary = InkPrimary
    val TextSecondary = InkSecondary
    val TextMuted = InkMuted
    val TextOnAccent = InkOnAccent
}

private val AeroDarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = InkOnAccent,
    primaryContainer = ObsidianSurfaceHigh,
    onPrimaryContainer = CyanElectric,
    secondary = EmeraldProtected,
    onSecondary = InkOnAccent,
    secondaryContainer = ObsidianSurfaceHigh,
    onSecondaryContainer = EmeraldSoft,
    tertiary = CyanDeep,
    onTertiary = InkPrimary,
    background = ObsidianBg,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkSecondary,
    outline = ObsidianSurfaceBorder,
    outlineVariant = ObsidianSurfaceBorder,
    error = CoralError,
    onError = InkPrimary
)

private val AeroShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AeroDarkColorScheme,
        typography = Typography,
        shapes = AeroShapes,
        content = content
    )
}
