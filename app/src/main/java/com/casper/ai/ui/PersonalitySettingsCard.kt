package com.casper.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.core.CasperRuntime
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch

@Composable
fun PersonalitySettingsCard(runtime: CasperRuntime) {
    val scope = rememberCoroutineScope()
    val nameValue by runtime.preferences.personalityName.collectAsState(initial = "")
    val style by runtime.preferences.personalityStyle.collectAsState(initial = "warm_companion")
    val humor by runtime.preferences.humor.collectAsState(initial = 35)
    val directness by runtime.preferences.directness.collectAsState(initial = 65)
    val warmth by runtime.preferences.warmth.collectAsState(initial = 65)
    val verbosity by runtime.preferences.verbosity.collectAsState(initial = 40)
    val challenge by runtime.preferences.challenge.collectAsState(initial = 55)
    val slang by runtime.preferences.slang.collectAsState(initial = 20)
    var name by remember(nameValue) { mutableStateOf(nameValue) }

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PanelBlack)) {
        Column(Modifier.padding(13.dp)) {
            Text("CASPER PERSONALITY", color = CasperPurple, fontSize = 10.sp)
            Text("These settings also respond to natural commands, such as ‘Casper, reduce humor to 10%.’", color = TextMuted, fontSize = 11.sp)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; scope.launch { runtime.preferences.setPersonalityName(it) } },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("What should Casper call you?") },
            )
            Text("STYLE: ${style.replace('_', ' ').uppercase()}", color = TextMuted, fontSize = 10.sp)
            Row(Modifier.fillMaxWidth()) {
                listOf("warm_companion", "calm_professional", "sharp_assistant", "playful").forEach { style ->
                    androidx.compose.material3.TextButton(onClick = { scope.launch { runtime.preferences.setPersonalityStyle(style) } }) { Text(style.substringBefore('_').uppercase(), fontSize = 9.sp) }
                }
            }
            PersonalitySlider("Humor", humor, scope) { runtime.preferences.setHumor(it) }
            PersonalitySlider("Directness", directness, scope) { runtime.preferences.setDirectness(it) }
            PersonalitySlider("Warmth", warmth, scope) { runtime.preferences.setWarmth(it) }
            PersonalitySlider("Detail", verbosity, scope) { runtime.preferences.setVerbosity(it) }
            PersonalitySlider("Challenge", challenge, scope) { runtime.preferences.setChallenge(it) }
            PersonalitySlider("Slang", slang, scope) { runtime.preferences.setSlang(it) }
        }
    }
}

@Composable
private fun PersonalitySlider(label: String, value: Int, scope: kotlinx.coroutines.CoroutineScope, save: suspend (Int) -> Unit) {
    var local by remember(label, value) { mutableStateOf(value.toFloat()) }
    Text("$label ${local.toInt()}%", color = TextPrimary, fontSize = 11.sp)
    Slider(value = local, onValueChange = { local = it }, onValueChangeFinished = { scope.launch { save(local.toInt()) } }, valueRange = 0f..100f)
}
