package com.casper.ai.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.core.CasperRuntime
import kotlinx.coroutines.launch

@Composable
fun AppearanceSettingsCard(runtime: CasperRuntime) {
    val scope = rememberCoroutineScope()
    val theme by runtime.preferences.appearanceTheme.collectAsState(initial = "neon")
    val density by runtime.preferences.appearanceDensity.collectAsState(initial = "balanced")
    val animations by runtime.preferences.appearanceAnimations.collectAsState(initial = true)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PanelBlack)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("CASPER APPEARANCE", color = CasperPurple, fontSize = 10.sp)
            Text("Change the app's colors and feel here or by telling Casper what you want.", color = TextMuted, fontSize = 11.sp)
            Text("COLOR THEME", color = TextMuted, fontSize = 9.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("neon", "blue", "green", "amber", "mono").forEach { item ->
                    Button(onClick = { scope.launch { runtime.preferences.setAppearanceTheme(item) } }, modifier = Modifier.height(42.dp), colors = ButtonDefaults.buttonColors(containerColor = if (theme == item) CasperPurple else PanelBlack)) { Text(item.uppercase(), fontSize = 9.sp) }
                }
            }
            Text("LAYOUT DENSITY", color = TextMuted, fontSize = 9.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("compact", "balanced", "spacious").forEach { item ->
                    Button(onClick = { scope.launch { runtime.preferences.setAppearanceDensity(item) } }, modifier = Modifier.height(42.dp), colors = ButtonDefaults.buttonColors(containerColor = if (density == item) CasperPurple else PanelBlack)) { Text(item.uppercase(), fontSize = 9.sp) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) { Text("ANIMATIONS", color = TextPrimary, fontSize = 12.sp); Text("Use motion and pulse effects.", color = TextMuted, fontSize = 10.sp) }
                Switch(checked = animations, onCheckedChange = { scope.launch { runtime.preferences.setAppearanceAnimations(it) } })
            }
        }
    }
}
