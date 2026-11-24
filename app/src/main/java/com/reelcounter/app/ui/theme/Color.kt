package com.reelcounter.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Fallback palette for devices without dynamic color (API < 31). Violet + reel pink. */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF7C3AED),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEDE4FF),
    onPrimaryContainer = Color(0xFF25005A),
    secondary = Color(0xFFC2185B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFD9E2),
    onSecondaryContainer = Color(0xFF3E001D),
    tertiary = Color(0xFF00796B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFB2F1E8),
    onTertiaryContainer = Color(0xFF00201C),
    background = Color(0xFFFDF8FF),
    onBackground = Color(0xFF1D1A22),
    surface = Color(0xFFFDF8FF),
    onSurface = Color(0xFF1D1A22),
    surfaceVariant = Color(0xFFE8E0F0),
    onSurfaceVariant = Color(0xFF4A4455),
    outline = Color(0xFF7B7486),
    outlineVariant = Color(0xFFCBC3D6),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFD0BCFF),
    onPrimary = Color(0xFF3A0080),
    primaryContainer = Color(0xFF5A1FB5),
    onPrimaryContainer = Color(0xFFEDE4FF),
    secondary = Color(0xFFFFB1C8),
    onSecondary = Color(0xFF5E1133),
    secondaryContainer = Color(0xFF8C0F44),
    onSecondaryContainer = Color(0xFFFFD9E2),
    tertiary = Color(0xFF7FD6CA),
    onTertiary = Color(0xFF003731),
    tertiaryContainer = Color(0xFF005048),
    onTertiaryContainer = Color(0xFFB2F1E8),
    background = Color(0xFF141218),
    onBackground = Color(0xFFE7E0EB),
    surface = Color(0xFF141218),
    onSurface = Color(0xFFE7E0EB),
    surfaceVariant = Color(0xFF4A4455),
    onSurfaceVariant = Color(0xFFCBC3D6),
    outline = Color(0xFF958E9F),
    outlineVariant = Color(0xFF4A4455),
)
