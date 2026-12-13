package com.casper.ai.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import com.casper.ai.settings.CasperPreferences

var SpaceBlack by mutableStateOf(Color(0xFF05090D))
var PanelBlack by mutableStateOf(Color(0xFF091018))
var PanelEdge by mutableStateOf(Color(0xFF2A2145))
var CasperPurple by mutableStateOf(Color(0xFF9C6FFF))
var CasperPurpleDim by mutableStateOf(Color(0xFF6047A6))
var CasperCyan by mutableStateOf(Color(0xFF16E0D0))
var CasperCyanDim by mutableStateOf(Color(0xFF0A8A86))
var SignalPink by mutableStateOf(Color(0xFFFF4FA3))
var SignalAmber by mutableStateOf(Color(0xFFFFC857))
var TextPrimary by mutableStateOf(Color(0xFFF1ECFF))
var TextMuted by mutableStateOf(Color(0xFF8C87A0))

@Composable
fun CasperTheme(preferences: CasperPreferences, content: @Composable () -> Unit) {
    val theme by preferences.appearanceTheme.collectAsState(initial = "neon")
    LaunchedEffect(theme) { applyAppearanceTheme(theme) }
    MaterialTheme(
        colorScheme = darkColorScheme(primary = CasperPurple, secondary = CasperCyan, tertiary = SignalPink, background = SpaceBlack, surface = PanelBlack, onPrimary = SpaceBlack, onSecondary = SpaceBlack, onBackground = TextPrimary, onSurface = TextPrimary),
        content = content,
    )
}

fun applyAppearanceTheme(theme: String) {
    when (theme) {
        "blue" -> { CasperPurple = Color(0xFF6EA8FF); CasperPurpleDim = Color(0xFF4267A5); CasperCyan = Color(0xFF72C7FF); CasperCyanDim = Color(0xFF397A9D); PanelEdge = Color(0xFF233B5B) }
        "green" -> { CasperPurple = Color(0xFF65D6A0); CasperPurpleDim = Color(0xFF3F9270); CasperCyan = Color(0xFFB5F36D); CasperCyanDim = Color(0xFF6F9D42); PanelEdge = Color(0xFF274636) }
        "amber" -> { CasperPurple = Color(0xFFFFB04D); CasperPurpleDim = Color(0xFFA36F32); CasperCyan = Color(0xFFFFE38A); CasperCyanDim = Color(0xFFAE9957); PanelEdge = Color(0xFF4E3820) }
        "mono" -> { CasperPurple = Color(0xFFD0D5DB); CasperPurpleDim = Color(0xFF858B94); CasperCyan = Color(0xFFF2F4F5); CasperCyanDim = Color(0xFF8D949D); PanelEdge = Color(0xFF3B4148) }
        else -> { CasperPurple = Color(0xFF9C6FFF); CasperPurpleDim = Color(0xFF6047A6); CasperCyan = Color(0xFF16E0D0); CasperCyanDim = Color(0xFF0A8A86); PanelEdge = Color(0xFF2A2145) }
    }
}
