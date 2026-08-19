package com.casper.ai.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.core.CasperRuntime
import com.casper.ai.research.ResearchClient
import com.casper.ai.security.SecretStore

@Composable
fun ResearchSettingsCard(runtime: CasperRuntime) {
    val context = LocalContext.current
    val secrets = remember { SecretStore(context.applicationContext) }
    val research = remember { ResearchClient(secrets) }
    var apiKey by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(research.hasSearchProvider()) }
    var status by remember { mutableStateOf(if (configured) "Brave Search configured" else "Search key not configured") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(5.dp),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Column(Modifier.fillMaxWidth()) {
                Text("WEB RESEARCH", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text(
                    if (configured) "Live Brave web search is armed. Public webpages can also be read directly."
                    else "Add a Brave Search API key to enable live web search. The key is encrypted with Android Keystore.",
                    color = TextMuted,
                    fontSize = 11.sp,
                )
            }
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Brave Search API key") },
                placeholder = { Text(if (configured) "Enter a replacement key" else "Paste key") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val clean = apiKey.trim()
                    if (clean.isBlank()) {
                        status = "Paste a key first."
                    } else {
                        research.saveBraveKey(clean)
                        apiKey = ""
                        configured = true
                        status = "Search key saved securely."
                        runtime.memory.logActivity("research_config", "Brave Search provider configured", "ok")
                    }
                }) { Text("SAVE KEY") }
                if (configured) {
                    Button(onClick = {
                        research.removeBraveKey()
                        configured = false
                        apiKey = ""
                        status = "Search key removed."
                        runtime.memory.logActivity("research_config", "Brave Search provider removed", "ok")
                    }) { Text("REMOVE") }
                }
            }
            Text(status, color = if (configured) CasperCyanDim else TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.height(1.dp))
            Text(
                "Public page reader blocks localhost, LAN/private IPs, link-local and multicast destinations before fetching.",
                color = TextMuted,
                fontSize = 10.sp,
            )
            Text(
                "GET BRAVE SEARCH KEY →",
                color = SignalPink,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://brave.com/search/api/"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }) { Text("OPEN BRAVE") }
        }
    }
}
