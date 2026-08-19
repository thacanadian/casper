package com.casper.ai.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SpaceBlack = Color(0xFF05090D)
val PanelBlack = Color(0xFF091018)
val PanelEdge = Color(0xFF2A2145)
val CasperPurple = Color(0xFF9C6FFF)
val CasperPurpleDim = Color(0xFF6047A6)
val CasperCyan = Color(0xFF16E0D0)
val CasperCyanDim = Color(0xFF0A8A86)
val SignalPink = Color(0xFFFF4FA3)
val SignalAmber = Color(0xFFFFC857)
val TextPrimary = Color(0xFFF1ECFF)
val TextMuted = Color(0xFF8C87A0)

private val CasperColors = darkColorScheme(
    primary = CasperPurple,
    secondary = CasperCyan,
    tertiary = SignalPink,
    background = SpaceBlack,
    surface = PanelBlack,
    onPrimary = SpaceBlack,
    onSecondary = SpaceBlack,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
)

@Composable
fun CasperTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CasperColors, content = content)
}
