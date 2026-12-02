package com.nexora.launcher.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NexBlack = Color(0xFF000000)
val NexSurface = Color(0xFF0E0E10)
val NexCard = Color(0xFF17090B)
val NexRed = Color(0xFFE11D2E)
val NexDarkRed = Color(0xFF7A0C14)
val NexText = Color(0xFFEDEDED)
val NexMuted = Color(0xFF9A9A9F)

private val NexoraColors = darkColorScheme(
    primary = NexRed,
    onPrimary = Color.White,
    secondary = NexDarkRed,
    onSecondary = Color.White,
    background = NexBlack,
    onBackground = NexText,
    surface = NexSurface,
    onSurface = NexText,
    surfaceVariant = NexCard,
    onSurfaceVariant = NexMuted,
    outline = NexDarkRed,
)

@Composable
fun NexoraTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NexoraColors, content = content)
}
