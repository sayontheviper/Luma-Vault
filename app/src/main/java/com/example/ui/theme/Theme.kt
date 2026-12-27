package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LumaVaultColorScheme = darkColorScheme(
    primary = LumaGold,
    onPrimary = ObsidianBlack,
    primaryContainer = LumaGoldSoft,
    onPrimaryContainer = LumaGoldBright,
    secondary = IvoryWhite,
    onSecondary = ObsidianBlack,
    secondaryContainer = ObsidianElevated,
    onSecondaryContainer = IvoryWhite,
    tertiary = AuraWarmAmber,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = IvoryWhite,
    surface = ObsidianSurface,
    onSurface = IvoryWhite,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = SilverText,
    outline = GlassBorderSubtle,
    outlineVariant = GlassHighlightMid,
    error = StatusCoral,
    onError = ObsidianBlack,
)

private val LumaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun LumaVaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LumaVaultColorScheme,
        typography = LumaTypography,
        shapes = LumaShapes,
        content = content,
    )
}
