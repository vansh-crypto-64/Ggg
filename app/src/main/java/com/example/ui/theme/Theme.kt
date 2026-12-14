package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val PrismDarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = StudioVoid,
    primaryContainer = CyanMuted,
    onPrimaryContainer = TextPrimary,
    secondary = AmberGlow,
    onSecondary = StudioVoid,
    secondaryContainer = AmberMuted,
    onSecondaryContainer = TextPrimary,
    tertiary = VioletNode,
    onTertiary = TextPrimary,
    tertiaryContainer = VioletMuted,
    onTertiaryContainer = TextPrimary,
    background = StudioVoid,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = StudioVoid,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurfaceElevated,
    surfaceContainerHigh = StudioSurfaceHighest,
    outline = StudioBorder,
    outlineVariant = StudioBorder.copy(alpha = 0.6f),
    error = CoralSeam,
    onError = StudioVoid
)

val PrismShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = PrismDarkColorScheme,
        typography = PrismTypography,
        shapes = PrismShapes,
        content = content
    )
}
