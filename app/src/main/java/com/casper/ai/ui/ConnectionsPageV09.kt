package com.casper.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.ai.CloudBrainConfig
import com.casper.ai.ai.OpenAiCloudBrain
import com.casper.ai.connections.ConnectionConfigStore
import com.casper.ai.connections.SpotifyPkceAuthManager
import com.casper.ai.core.CasperRuntime
import com.casper.ai.research.ResearchClient
import com.casper.ai.security.SecretStore
import com.casper.ai.voicemail.VoicemailToolExecutor

private enum class ConnectionsModeV09 { ACCOUNTS, SETUP }

@Composable
fun ConnectionsPageV09(runtime: CasperRuntime) {
    var mode by remember { mutableStateOf(ConnectionsModeV09.ACCOUNTS) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            ConnectionModeButton("ACCOUNTS", mode == ConnectionsModeV09.ACCOUNTS, Modifier.weight(1f)) { mode = ConnectionsModeV09.ACCOUNTS }
            ConnectionModeButton("MORE SETUP", mode == ConnectionsModeV09.SETUP, Modifier.weight(1f)) { mode = ConnectionsModeV09.SETUP }
        }
        when (mode) {
            ConnectionsModeV09.ACCOUNTS -> ConnectionsPage(runtime)
            ConnectionsModeV09.SETUP -> ConnectionsExpansionPageV09(runtime)
        }
    }
}

@Composable
private fun ConnectionModeButton(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) CasperPurple else PanelBlack,
            contentColor = if (selected) Color.White else TextMuted,
        ),
        border = if (selected) null else BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(9.dp),
    ) { Text(label, fontFamily = FontFamily.Monospace, fontSize = 9.sp) }
}

@Composable
private fun ConnectionsExpansionPageV09(runtime: CasperRuntime) {
    val context = LocalContext.current.applicationContext
    val config = remember { ConnectionConfigStore(context) }
    val secrets = remember { SecretStore(context) }
    val research = remember { ResearchClient(secrets) }
    val cloudBrain = remember { OpenAiCloudBrain(context) }
    val voicemail = remember { VoicemailToolExecutor(context, runtime.memory) }
    var microsoftId by remember { mutableStateOf(config.microsoftClientId) }
    var spotifyId by remember { mutableStateOf(config.spotifyClientId) }
    var tavilyKey by remember { mutableStateOf("") }
    var openAiKey by remember { mutableStateOf("") }
    var cloudEnabled by remember { mutableStateOf(cloudBrain.config.enabled) }
    var cloudModel by remember { mutableStateOf(cloudBrain.config.model) }
    var voicemailEnabled by remember { mutableStateOf(voicemail.preferences.enabled) }
    var voicemailCloudTranscription by remember { mutableStateOf(voicemail.preferences.allowCloudTranscription) }
    var voicemailProtectContacts by remember { mutableStateOf(voicemail.preferences.protectKnownContacts) }
    var voicemailProtectMissing by remember { mutableStateOf(voicemail.preferences.protectMissingTranscript) }
    var status by remember { mutableStateOf("") }
    var revision by remember { mutableStateOf(0) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("CONNECTION SETUP // V0.10.1", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Existing secrets and OAuth tokens stay encrypted in the same Android Keystore vault used by earlier CASPER versions. v0.10 adds Cloud Brain without replacing Safe Brain.", color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)

        SetupCardV09(
            "CASPER CLOUD BRAIN // OPENAI",
            when {
                cloudBrain.isConfigured() -> "ONLINE · $cloudModel"
                secrets.has(SecretStore.OPENAI_API_KEY) && !cloudEnabled -> "Configured · disabled"
                else -> "Needs OpenAI API key for full conversational intelligence"
            },
        ) {
            Text(
                "This is the smart conversational layer. CASPER still owns the tools, permissions, memory and phone actions; the model decides what you mean and talks naturally around the results. API usage is billed separately from a ChatGPT subscription.",
                color = TextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
            OutlinedTextField(
                value = openAiKey,
                onValueChange = { openAiKey = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("OpenAI API key") },
                supportingText = { Text("Encrypted with the existing Android Keystore. Never stored in CASPER memory or logs.") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(onClick = {
                    val clean = openAiKey.trim()
                    if (clean.isBlank()) status = "Paste an OpenAI API key first."
                    else {
                        cloudBrain.saveApiKey(clean)
                        cloudBrain.config.enabled = true
                        cloudEnabled = true
                        openAiKey = ""
                        revision++
                        runtime.memory.logActivity("cloud_brain_config", "OpenAI Cloud Brain credential saved in Android Keystore", "ok")
                        status = "Cloud Brain enabled. Your next normal conversation will use $cloudModel."
                    }
                }) { Text("SAVE + ENABLE") }
                if (secrets.has(SecretStore.OPENAI_API_KEY)) {
                    Button(onClick = {
                        cloudBrain.removeApiKey()
                        revision++
                        status = "Cloud Brain key removed. CASPER fell back to Safe Brain; other connections are untouched."
                    }) { Text("REMOVE KEY") }
                }
            }
            Text("MODEL", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(
                    CloudBrainConfig.DEFAULT_MODEL to "SMART / FAST",
                    CloudBrainConfig.BEST_MODEL to "MAX",
                ).forEach { (model, label) ->
                    Button(
                        onClick = {
                            cloudBrain.config.model = model
                            cloudModel = model
                            revision++
                            status = "Cloud Brain model set to $model."
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = if (cloudModel == model) CasperPurple else Color(0xFF101A22)),
                    ) { Text(label, fontSize = 9.sp) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(onClick = {
                    cloudBrain.config.enabled = !cloudEnabled
                    cloudEnabled = cloudBrain.config.enabled
                    revision++
                    status = if (cloudEnabled) "Cloud Brain enabled." else "Cloud Brain disabled; Safe Brain remains available."
                }) { Text(if (cloudEnabled) "DISABLE CLOUD" else "ENABLE CLOUD") }
            }
        }

        SetupCardV09(
            "VOICEMAIL INTELLIGENCE",
            when {
                voicemail.hasNativeReadAccess() && voicemail.hasNativeWriteAccess() -> "DIRECT PROVIDER · read/write"
                voicemail.hasNativeReadAccess() -> "DIRECT PROVIDER · read-only"
                else -> "PHONE UI / TRANSCRIPT FALLBACK"
            },
        ) {
            Text(
                "CASPER can review voicemail transcripts, tell you what matters, and propose obvious junk for trash. Modern Android restricts direct voicemail audio/write access to eligible role/privileged apps, so CASPER uses Samsung/Google Phone visual-voicemail transcripts and Accessibility when direct provider access is unavailable.",
                color = TextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
            VoicemailSettingToggleV0101("ENABLE", "Let CASPER review voicemail signals and transcripts.", voicemailEnabled) {
                voicemailEnabled = it
                voicemail.preferences.enabled = it
                revision++
            }
            VoicemailSettingToggleV0101(
                "CLOUD AUDIO TRANSCRIPTION",
                "If Android exposes voicemail audio, allow CASPER to stream missing audio to OpenAI gpt-transcribe. CASPER does not save an audio copy.",
                voicemailCloudTranscription,
            ) {
                voicemailCloudTranscription = it
                voicemail.preferences.allowCloudTranscription = it
                revision++
            }
            VoicemailSettingToggleV0101("PROTECT KNOWN CONTACTS", "Never auto-trash a voicemail whose number resolves to a saved contact.", voicemailProtectContacts) {
                voicemailProtectContacts = it
                voicemail.preferences.protectKnownContacts = it
                revision++
            }
            VoicemailSettingToggleV0101("PROTECT NO-TRANSCRIPT MESSAGES", "Never auto-trash when CASPER cannot reliably read/transcribe the message.", voicemailProtectMissing) {
                voicemailProtectMissing = it
                voicemail.preferences.protectMissingTranscript = it
                revision++
            }
            Text(
                "Junk cleanup is confirmation-gated. Even after approval, a separate hard safety gate refuses known contacts, missing/ambiguous transcripts, and messages with appointment/job/client/medical/legal/financial/security signals.",
                color = CasperCyan,
                fontSize = 10.sp,
                lineHeight = 15.sp,
            )
        }

        SetupCardV09("MICROSOFT 365 / TEAMS", if (config.microsoftClientId.isBlank()) "Needs public Client ID" else "Client ID configured") {
            OutlinedTextField(
                value = microsoftId,
                onValueChange = { microsoftId = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Microsoft Application (client) ID") },
                supportingText = { Text("Public identifier. Access tokens still come from OAuth and remain encrypted.") },
            )
            Button(onClick = {
                config.microsoftClientId = microsoftId
                revision++
                status = if (microsoftId.isBlank()) "Microsoft Client ID removed." else "Microsoft Client ID saved."
            }) { Text("SAVE MICROSOFT ID") }
        }

        SetupCardV09("SPOTIFY // NATIVE PKCE", if (config.spotifyClientId.isBlank()) "Needs public Client ID" else "Client ID configured · ready for Connect") {
            Text("In the Spotify developer dashboard, add this exact Redirect URI once:", color = TextMuted, fontSize = 10.sp)
            Text(SpotifyPkceAuthManager.REDIRECT_URI, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            OutlinedTextField(
                value = spotifyId,
                onValueChange = { spotifyId = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Spotify Client ID") },
                supportingText = { Text("Public identifier. Authorization Code + PKCE; no Spotify Client Secret belongs in the APK.") },
            )
            Button(onClick = {
                config.spotifyClientId = spotifyId
                revision++
                status = if (spotifyId.isBlank()) "Spotify Client ID removed." else "Spotify Client ID saved. Go to ACCOUNTS → Spotify → CONNECT."
            }) { Text("SAVE SPOTIFY ID") }
        }

        SetupCardV09("LIVE WEB SEARCH", "Active provider: ${research.searchProviderLabel()}") {
            Text("Tavily is preferred when configured; an existing Brave key remains intact and works as fallback.", color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            OutlinedTextField(
                value = tavilyKey,
                onValueChange = { tavilyKey = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Tavily API key") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(onClick = {
                    val clean = tavilyKey.trim()
                    if (clean.isBlank()) status = "Paste a Tavily key first."
                    else {
                        research.saveTavilyKey(clean)
                        tavilyKey = ""
                        revision++
                        runtime.memory.logActivity("connection_tavily", "Tavily search key saved in Android Keystore", "ok")
                        status = "Tavily enabled for live web search."
                    }
                }) { Text("SAVE TAVILY") }
                if (secrets.has(SecretStore.TAVILY_SEARCH_KEY)) {
                    Button(onClick = {
                        research.removeTavilyKey()
                        revision++
                        status = "Tavily removed. Brave will be used if its existing key is still configured."
                    }) { Text("REMOVE") }
                }
            }
        }

        SetupCardV09("CASPER CONNECT RELAY", if (config.oauthBrokerBaseUrl.startsWith("https://")) "Relay configured" else "Still needed for Monday OAuth / Microsoft") {
            Text(
                "Spotify does not depend on this relay. Monday OAuth and Microsoft still use the private HTTPS relay architecture so provider secrets never ship inside the Android app.",
                color = TextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        }

        SetupCardV09("NEXT CONNECTIONS", "Designed into the expansion queue") {
            ConnectionRoadmapRow("Slack", "Messages, channels, work alerts")
            ConnectionRoadmapRow("Notion", "Docs, knowledge, project context")
            ConnectionRoadmapRow("Samsung SmartThings", "Home/device automation")
            ConnectionRoadmapRow("Home Assistant", "Private smart-home control")
            ConnectionRoadmapRow("Canva", "Design/project workflows")
            Text("These stay roadmap targets until real authorization and health checks exist. CASPER will not fake a Connected state.", color = TextMuted, fontSize = 10.sp, lineHeight = 15.sp)
        }

        if (status.isNotBlank()) Text(status, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Text("CONFIG REV // $revision", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun VoicemailSettingToggleV0101(title: String, detail: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = TextMuted, fontSize = 9.sp, lineHeight = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable
private fun SetupCardV09(title: String, status: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(status, color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            content()
        }
    }
}

@Composable
private fun ConnectionRoadmapRow(name: String, use: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(name, color = TextPrimary, fontSize = 11.sp)
        Text(use, color = TextMuted, fontSize = 10.sp)
    }
}
