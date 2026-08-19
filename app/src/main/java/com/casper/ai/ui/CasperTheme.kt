package com.casper.ai.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SpaceBlack = Color(0xFF06060A)
val PanelBlack = Color(0xFF0D0D14)
val PanelEdge = Color(0xFF252139)
val CasperViolet = Color(0xFF8B7CFF)
val CasperVioletDim = Color(0xFF5D50C7)
val CasperGlow = Color(0xFFB9AEFF)
val SignalPink = Color(0xFFFF5A9E)
val SignalAmber = Color(0xFFFFC857)
val TextPrimary = Color(0xFFF5F3FF)
val TextMuted = Color(0xFF9690AA)

// Compatibility aliases while the rest of the UI migrates to the new brand vocabulary.
val CasperCyan = CasperViolet
val CasperCyanDim = CasperVioletDim

private val CasperColors = darkColorScheme(
    primary = CasperViolet,
    secondary = CasperGlow,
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
