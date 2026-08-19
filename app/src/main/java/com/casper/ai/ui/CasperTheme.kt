package com.casper.ai.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SpaceBlack = Color(0xFF05090D)
val PanelBlack = Color(0xFF09131A)
val PanelEdge = Color(0xFF12313A)
val CasperCyan = Color(0xFF16E0D0)
val CasperCyanDim = Color(0xFF0A8A86)
val SignalPink = Color(0xFFFF4FA3)
val SignalAmber = Color(0xFFFFC857)
val TextPrimary = Color(0xFFE5FCFA)
val TextMuted = Color(0xFF6E9298)

private val CasperColors = darkColorScheme(
    primary = CasperCyan,
    secondary = SignalPink,
    tertiary = SignalAmber,
    background = SpaceBlack,
    surface = PanelBlack,
    onPrimary = SpaceBlack,
    onBackground = TextPrimary,
    onSurface = TextPrimary
)

@Composable
fun CasperTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CasperColors, content = content)
}
