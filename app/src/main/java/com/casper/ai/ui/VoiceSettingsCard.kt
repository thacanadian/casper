package com.casper.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.core.CasperRuntime

@Composable
fun VoiceSettingsCard(runtime: CasperRuntime) {
    var profile by remember { mutableStateOf(runtime.voice.voiceProfile()) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(5.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text("CASPER VOICE // COMMANDER", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(
                "Young-professional delivery: calm, confident and relaxed by default; sharper and more executive when the task gets serious.",
                color = TextPrimary,
                fontSize = 11.sp,
            )
            if (profile == null) {
                Text("TTS is still initializing. Tap refresh in a moment.", color = TextMuted, fontSize = 10.sp)
            } else {
                val current = profile!!
                Text("VOICE // ${current.voiceName}", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Text("${current.locale} · ${if (current.networkRequired) "network" else "local"} · quality ${current.quality} · latency ${current.latency}", color = TextMuted, fontSize = 9.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { runtime.voice.previewVoice() }) { Text("TEST VOICE") }
                Button(onClick = { profile = runtime.voice.voiceProfile() }) { Text("REFRESH") }
            }
        }
    }
}
