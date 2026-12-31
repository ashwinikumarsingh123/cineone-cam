package com.cineone.camera.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CineBlack = Color(0xFF000000)
val CineSurface = Color(0xFF141416)
val CineSurfaceElevated = Color(0xFF1F1F23)
val CineYellow = Color(0xFFFFD600)
val CineRed = Color(0xFFFF3B30)
val CineWhite = Color(0xFFFFFFFF)
val CineMuted = Color(0xFF8E8E93)
val CineTranslucentDark = Color(0x99000000)
val CineTranslucentPill = Color(0x88141416)

private val CineDarkColorScheme = darkColorScheme(
    primary = CineYellow,
    onPrimary = CineBlack,
    secondary = CineWhite,
    onSecondary = CineBlack,
    background = CineBlack,
    onBackground = CineWhite,
    surface = CineSurface,
    onSurface = CineWhite,
    surfaceVariant = CineSurfaceElevated,
    onSurfaceVariant = CineMuted,
    error = CineRed,
    onError = CineWhite,
)

@Composable
fun CineOneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CineDarkColorScheme,
        content = content
    )
}
