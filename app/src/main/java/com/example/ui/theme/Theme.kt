package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val WyzeDarkScheme = darkColorScheme(
    primary = CrimsonPrimary,
    onPrimary = TextPrimary,
    primaryContainer = CrimsonContainer,
    onPrimaryContainer = CrimsonSoft,
    secondary = CrimsonDeep,
    onSecondary = TextPrimary,
    secondaryContainer = ObsidianSurfaceHighest,
    onSecondaryContainer = TextPrimary,
    tertiary = CrimsonSoft,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = Color(0xFF2B2B31),
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1F1F24),
    error = Color(0xFFFF6B6B),
    onError = ObsidianBg
)

private val WyzeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun WyzeTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = WyzeDarkScheme,
        typography = Typography,
        shapes = WyzeShapes,
        content = content
    )
}
