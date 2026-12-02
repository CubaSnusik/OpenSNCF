package com.opensncf.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.opensncf.app.data.StatusKind

private val Light = lightColorScheme(
    primary = Color(0xFF1D4E89),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E6F8),
    onPrimaryContainer = Color(0xFF0B2547),
    secondary = Color(0xFF8E3B76),
    secondaryContainer = Color(0xFFF6DDEB),
    tertiaryContainer = Color(0xFFFFE8C2),
    onTertiaryContainer = Color(0xFF3D2600),
    background = Color(0xFFF7F8FA),
    surface = Color(0xFFF7F8FA),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9C7F0),
    onPrimary = Color(0xFF0B2547),
    primaryContainer = Color(0xFF1F3A60),
    onPrimaryContainer = Color(0xFFD8E6F8),
    secondary = Color(0xFFE6B3D4),
    secondaryContainer = Color(0xFF5B1A4A),
    tertiaryContainer = Color(0xFF4F3A10),
    onTertiaryContainer = Color(0xFFFFE2B0),
    background = Color(0xFF121418),
    surface = Color(0xFF121418),
)

@Composable
fun OpenSncfTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

val StatusOkColor = Color(0xFF2E9E5B)

fun StatusKind.color(): Color = when (this) {
    StatusKind.OK -> Color(0xFF2E9E5B)
    StatusKind.WARN -> Color(0xFFE08A00)
    StatusKind.BAD -> Color(0xFFD93025)
    StatusKind.NEUTRAL -> Color(0xFF7A8591)
}
