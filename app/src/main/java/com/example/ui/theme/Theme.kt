package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ClipVibeDarkColorScheme = darkColorScheme(
    primary = ElectricCoral,
    onPrimary = PureWhite,
    primaryContainer = ElectricCoralDark,
    onPrimaryContainer = PureWhite,
    secondary = ElectricCyan,
    onSecondary = ObsidianBg,
    secondaryContainer = ElectricCyanContainer,
    onSecondaryContainer = PureWhite,
    tertiary = AmberGold,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = PureWhite,
    surface = ObsidianSurface,
    onSurface = PureWhite,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = MutedSlate,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    outline = SubtleOutline,
    error = ErrorRed,
    onError = PureWhite
)

@Composable
fun ClipVibeTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ClipVibeDarkColorScheme,
        typography = ClipVibeTypography,
        content = content
    )
}
