package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = BroadcastCyan,
    onPrimary = BroadcastOnCyan,
    primaryContainer = BroadcastCyanContainer,
    onPrimaryContainer = BroadcastOnCyanContainer,
    secondary = BroadcastCoral,
    onSecondary = BroadcastOnCoral,
    secondaryContainer = BroadcastCoralContainer,
    onSecondaryContainer = BroadcastOnCoralContainer,
    tertiary = BroadcastAmber,
    onTertiary = Color(0xFF281800),
    background = ObsidianBackground,
    onBackground = BroadcastTextPrimary,
    surface = ObsidianSurface,
    onSurface = BroadcastTextPrimary,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = BroadcastTextSecondary,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = BroadcastCoral,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = Color(0xFF00201A),
    secondary = LightSecondary,
    onSecondary = Color.White,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    outline = LightOutline
)

val PulsoShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PulsoTvTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PulsoTypography,
        shapes = PulsoShapes,
        content = content
    )
}
