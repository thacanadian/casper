package com.casper.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.core.CasperRuntime
import com.casper.ai.voice.VoiceManager

@Composable
fun VoiceSettingsCard(runtime: CasperRuntime) {
    var refresh by remember { mutableIntStateOf(0) }
    var profile by remember(refresh) { mutableStateOf(runtime.voice.voiceProfile()) }
    val voices = remember(refresh) { runtime.voice.availableVoices() }
    val currentPreset = remember(refresh) { runtime.voice.currentPreset() }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(9.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("CASPER VOICE // V0.9", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(
                "Pick any installed US-English Android voice, then tune its personality. AUTO delivery shifts chill ↔ executive based on what CASPER is saying.",
                color = TextPrimary,
                fontSize = 11.sp,
            )
            if (profile == null) {
                Text("TTS is still initializing. Tap refresh in a moment.", color = TextMuted, fontSize = 10.sp)
            } else {
                val current = profile!!
                Text("VOICE // ${current.voiceName}", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Text("${current.locale} · ${if (current.networkRequired) "network" else "local"} · ${current.preset}", color = TextMuted, fontSize = 9.sp)
            }

            Text("DELIVERY", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VoiceManager.VoicePreset.entries.forEach { preset ->
                    Button(
                        onClick = { runtime.voice.setPreset(preset); refresh++ },
                        modifier = Modifier.height(44.dp),
                    ) { Text(if (preset == currentPreset) "✓ ${preset.label}" else preset.label, fontSize = 9.sp) }
                }
            }

            Text("INSTALLED VOICES", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            if (voices.isEmpty()) {
                Text("No selectable voices reported yet. Android TTS may still be initializing.", color = TextMuted, fontSize = 10.sp)
            } else {
                voices.take(12).forEach { option ->
                    Button(
                        onClick = { runtime.voice.selectVoice(option.name); refresh++ },
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                    ) {
                        val selected = profile?.voiceName == option.name
                        Text("${if (selected) "✓ " else ""}${option.name} · ${if (option.networkRequired) "NET" else "LOCAL"}", fontSize = 9.sp)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { runtime.voice.previewVoice() }) { Text("TEST CHILL") }
                Button(onClick = { runtime.voice.previewExecutive() }) { Text("TEST EXEC") }
                Button(onClick = { refresh++; profile = runtime.voice.voiceProfile() }) { Text("REFRESH") }
            }
        }
    }
}
