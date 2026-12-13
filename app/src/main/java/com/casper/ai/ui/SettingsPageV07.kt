package com.casper.ai.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.casper.ai.assistant.AssistantScheduler
import com.casper.ai.core.CasperRuntime
import com.casper.ai.presence.CasperPresenceService
import com.casper.ai.research.ResearchClient
import com.casper.ai.security.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class SettingsSectionV07(val label: String) {
    OVERVIEW("OVERVIEW"),
    ASSISTANT("ASSISTANT"),
    VOICE("VOICE"),
    APPEARANCE("LOOK & FEEL"),
    DEVICE("DEVICE"),
    INTELLIGENCE("AI + WEB"),
    ADVANCED("ADVANCED"),
}

@Composable
fun SettingsPageV07(runtime: CasperRuntime, openConnections: () -> Unit) {
    var section by remember { mutableStateOf(SettingsSectionV07.OVERVIEW) }
    var search by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("SYSTEM SETTINGS", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Text("Big controls, clear sections, no scavenger hunt.", color = TextMuted, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search CASPER settings" },
                singleLine = true,
                label = { Text("Search settings") },
                placeholder = { Text("voice, overlay, notifications, model…") },
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                SettingsSectionV07.entries.forEach { item ->
                    val selected = item == section
                    Button(
                        onClick = { section = item; search = "" },
                        modifier = Modifier.height(46.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selected) CasperPurple else PanelBlack,
                            contentColor = if (selected) Color.White else TextMuted,
                        ),
                        border = if (selected) null else BorderStroke(1.dp, PanelEdge),
                        shape = RoundedCornerShape(10.dp),
                    ) { Text(item.label, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
                }
            }
        }

        if (search.isNotBlank()) {
            SettingsSearchResults(search, onSection = { section = it; search = "" }, openConnections = openConnections)
        } else {
            when (section) {
                SettingsSectionV07.OVERVIEW -> SettingsOverview(runtime, openConnections)
                SettingsSectionV07.ASSISTANT -> AssistantSettings(runtime)
                SettingsSectionV07.VOICE -> VoicePresenceSettings(runtime)
                SettingsSectionV07.APPEARANCE -> AppearanceSettings(runtime)
                SettingsSectionV07.DEVICE -> DeviceSettings(runtime)
                SettingsSectionV07.INTELLIGENCE -> IntelligenceSettings(runtime)
                SettingsSectionV07.ADVANCED -> AdvancedSystemSettings(runtime, openConnections)
            }
        }
    }
}

@Composable
private fun SettingsSearchResults(
    query: String,
    onSection: (SettingsSectionV07) -> Unit,
    openConnections: () -> Unit,
) {
    data class Result(val title: String, val subtitle: String, val keywords: String, val section: SettingsSectionV07? = null, val connections: Boolean = false)
    val all = listOf(
        Result("Connections", "Google, Gmail, GitHub, Monday, Microsoft, Spotify", "connect api oauth account gmail github monday microsoft spotify mail", connections = true),
        Result("Personality + Assistant", "Humor, directness, warmth, detail, challenge and slang", "personality humor directness warmth verbosity detail challenge slang style assistant proactive pulse alerts background", SettingsSectionV07.ASSISTANT),
        Result("Voice + Presence", "Wake word, speak replies, interrupt, voice profile", "voice tts speech wake word presence microphone interrupt", SettingsSectionV07.VOICE),
        Result("Look + Feel", "Colors, density, animations and visual style", "appearance colors theme layout density animations vibe ui look feel", SettingsSectionV07.APPEARANCE),
        Result("Device Control", "Accessibility, overlay, notification access, permissions", "accessibility overlay notification permissions device control", SettingsSectionV07.DEVICE),
        Result("Local AI", "Install/import the local LiteRT-LM brain", "model ai local brain litert gemma hugging face", SettingsSectionV07.INTELLIGENCE),
        Result("Web Research", "Brave Search key and research capability", "web search brave research api key", SettingsSectionV07.INTELLIGENCE),
        Result("Diagnostics", "Check every CASPER subsystem at a glance", "diagnostic status setup online ready", SettingsSectionV07.OVERVIEW),
        Result("Advanced", "Manual model import and developer controls", "advanced developer import token legacy", SettingsSectionV07.ADVANCED),
    )
    val terms = query.lowercase().split(Regex("\\s+")).filter(String::isNotBlank)
    val matches = all.filter { row -> terms.all { term -> (row.title + " " + row.subtitle + " " + row.keywords).lowercase().contains(term) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("SEARCH RESULTS", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))
        if (matches.isEmpty()) {
            AccessibleSettingsCard { Text("No settings match “$query”.", color = TextMuted) }
        } else {
            matches.forEach { row ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { if (row.connections) openConnections() else row.section?.let(onSection) },
                    colors = CardDefaults.cardColors(containerColor = PanelBlack),
                    border = BorderStroke(1.dp, PanelEdge),
                    shape = RoundedCornerShape(11.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(row.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(row.subtitle, color = TextMuted, fontSize = 11.sp)
                        Text("OPEN →", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                }
                Spacer(Modifier.height(7.dp))
            }
        }
    }
}

@Composable
private fun SettingsOverview(runtime: CasperRuntime, openConnections: () -> Unit) {
    val assistantMode by runtime.preferences.assistantMode.collectAsState(initial = false)
    val wakeEnabled by runtime.preferences.wakeWordEnabled.collectAsState(initial = true)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        AccessibleSettingsCard {
            Text("QUICK SETUP", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text("The stuff you'll actually touch most.", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusBadgeV07("PRESENCE", wakeEnabled, Modifier.weight(1f))
                StatusBadgeV07("ASSISTANT", assistantMode, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = openConnections, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(9.dp)) {
                Text("OPEN CONNECTIONS")
            }
        }
        Spacer(Modifier.height(10.dp))
        SystemDiagnosticsCard(runtime)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun AssistantSettings(runtime: CasperRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val assistantMode by runtime.preferences.assistantMode.collectAsState(initial = false)
    val urgentAlerts by runtime.preferences.urgentAssistantAlerts.collectAsState(initial = true)
    val pulseMinutes by runtime.preferences.assistantPulseMinutes.collectAsState(initial = 60)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        PersonalitySettingsCard(runtime)
        Spacer(Modifier.height(10.dp))
        SettingsToggleV07("ACTUAL ASSISTANT MODE", "Let CASPER run battery-aware background intelligence and surface meaningful changes.", assistantMode) { enabled ->
            scope.launch {
                runtime.preferences.setAssistantMode(enabled)
                AssistantScheduler.sync(context, enabled, pulseMinutes, runImmediately = enabled)
            }
        }
        Spacer(Modifier.height(8.dp))
        SettingsToggleV07("URGENT ALERTS", "High-priority briefings may appear as notifications. This never bypasses action confirmation.", urgentAlerts) {
            scope.launch { runtime.preferences.setUrgentAssistantAlerts(it) }
        }
        Spacer(Modifier.height(8.dp))
        AccessibleSettingsCard {
            Text("BACKGROUND CADENCE", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text("About every $pulseMinutes minutes. Android may batch work to protect battery.", color = TextMuted, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(30, 60, 120, 240).forEach { minutes ->
                    Button(onClick = {
                        scope.launch {
                            runtime.preferences.setAssistantPulseMinutes(minutes)
                            if (assistantMode) AssistantScheduler.sync(context, true, minutes)
                        }
                    }, modifier = Modifier.height(46.dp)) { Text(if (minutes < 60) "${minutes}M" else "${minutes / 60}H") }
                }
            }
            Button(onClick = { AssistantScheduler.runNow(context) }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("RUN INTELLIGENCE PULSE NOW") }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun VoicePresenceSettings(runtime: CasperRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tapToInterrupt by runtime.preferences.tapToInterrupt.collectAsState(initial = true)
    val speakReplies by runtime.preferences.speakReplies.collectAsState(initial = true)
    val wakeEnabled by runtime.preferences.wakeWordEnabled.collectAsState(initial = true)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        SettingsToggleV07("CASPER PRESENCE", "Listen locally for “Casper” / “Hey Casper” while enabled.", wakeEnabled) { enabled ->
            scope.launch { runtime.preferences.setWakeWordEnabled(enabled) }
            val serviceIntent = Intent(context, CasperPresenceService::class.java)
            if (enabled) ContextCompat.startForegroundService(context, serviceIntent.setAction(CasperPresenceService.ACTION_START)) else context.stopService(serviceIntent)
        }
        Spacer(Modifier.height(8.dp))
        SettingsToggleV07("SPEAK REPLIES", "Read CASPER responses aloud with the Commander voice profile.", speakReplies) {
            scope.launch { runtime.preferences.setSpeakReplies(it) }
        }
        Spacer(Modifier.height(8.dp))
        SettingsToggleV07("TAP TO INTERRUPT", "Tap the floating core while CASPER is speaking to cut in immediately.", tapToInterrupt) {
            scope.launch { runtime.preferences.setTapToInterrupt(it) }
        }
        Spacer(Modifier.height(8.dp))
        VoiceSettingsCard(runtime)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun AppearanceSettings(runtime: CasperRuntime) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        AppearanceSettingsCard(runtime)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun DeviceSettings(runtime: CasperRuntime) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        PermissionCardV07("NOTIFICATION INTELLIGENCE", "Read, rank, summarize, dismiss and reply to supported notifications.") {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        Spacer(Modifier.height(8.dp))
        PermissionCardV07("DEVICE CONTROL", "Accessibility gives CASPER grounded screen maps, semantic controls, taps, swipes and navigation.") {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        Spacer(Modifier.height(8.dp))
        PermissionCardV07("OVERLAY / FLOATING CORE", "Show the CASPER Presence HUD over other apps.") {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply { data = Uri.parse("package:${context.packageName}") })
        }
        Spacer(Modifier.height(8.dp))
        PermissionCardV07("BATTERY / BACKGROUND", "Tune Android battery handling only if Presence or Assistant Mode is being suspended.") {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        Spacer(Modifier.height(10.dp))
        SystemDiagnosticsCard(runtime)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun IntelligenceSettings(runtime: CasperRuntime) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        ModelBootstrapCard(runtime)
        Spacer(Modifier.height(10.dp))
        WebResearchCardV07(runtime)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun AdvancedSystemSettings(runtime: CasperRuntime, openConnections: () -> Unit) {
    val scope = rememberCoroutineScope()
    val modelPath by runtime.modelManager.modelPath.collectAsState()
    var message by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val result = runtime.modelManager.importModel(uri)
                message = result.fold(
                    onSuccess = { "Imported ${it.length() / (1024 * 1024)} MB local core." },
                    onFailure = { "Model import failed: ${it.message}" },
                )
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        AccessibleSettingsCard {
            Text("MANUAL MODEL CONTROL", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text("The one-tap model installer is under AI + WEB. This keeps the original manual .litertlm import path available.", color = TextMuted, fontSize = 11.sp)
            Button(onClick = { picker.launch(arrayOf("application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("IMPORT .LITERTLM") }
            if (modelPath != null) Button(onClick = { runtime.modelManager.deleteModel(); message = "Local model removed." }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("REMOVE LOCAL MODEL") }
            if (message.isNotBlank()) Text(message, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        }
        Spacer(Modifier.height(10.dp))
        AccessibleSettingsCard {
            Text("CONNECTION DEVELOPER OPTIONS", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text("OAuth app IDs, relay provisioning and legacy token fallbacks live inside Connections → Advanced Connections.", color = TextMuted, fontSize = 11.sp)
            Button(onClick = openConnections, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("OPEN ADVANCED CONNECTIONS") }
        }
        Spacer(Modifier.height(10.dp))
        SystemDiagnosticsCard(runtime)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun WebResearchCardV07(runtime: CasperRuntime) {
    val context = LocalContext.current
    val secrets = remember { SecretStore(context.applicationContext) }
    val research = remember { ResearchClient(secrets) }
    var key by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(research.hasSearchProvider()) }
    var status by remember { mutableStateOf(if (configured) "Brave Search connected" else "Brave Search not configured") }

    AccessibleSettingsCard {
        Text("WEB RESEARCH", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Text("Live search is an API-key service rather than an account OAuth connection, so it stays here instead of cluttering Connections.", color = TextMuted, fontSize = 11.sp)
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Brave Search API key") },
            placeholder = { Text(if (configured) "Paste replacement key" else "Paste key") },
            visualTransformation = PasswordVisualTransformation(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val clean = key.trim()
                if (clean.isBlank()) status = "Paste a key first." else {
                    research.saveBraveKey(clean); key = ""; configured = true; status = "Brave Search key saved securely."
                    runtime.memory.logActivity("research_config", "Brave Search provider configured", "ok")
                }
            }, modifier = Modifier.height(48.dp)) { Text("SAVE") }
            if (configured) Button(onClick = {
                research.removeBraveKey(); configured = false; status = "Brave Search removed."
            }, modifier = Modifier.height(48.dp)) { Text("REMOVE") }
            Button(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://brave.com/search/api/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, modifier = Modifier.height(48.dp)) { Text("GET KEY") }
        }
        Text(status, color = if (configured) CasperCyan else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
    }
}

@Composable
private fun SettingsToggleV07(title: String, description: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$title. $description. ${if (checked) "On" else "Off"}" },
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, if (checked) CasperPurple.copy(alpha = 0.45f) else PanelEdge),
        shape = RoundedCornerShape(11.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(description, color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            }
            Switch(checked = checked, onCheckedChange = onChecked)
        }
    }
}

@Composable
private fun PermissionCardV07(title: String, description: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).semantics { contentDescription = "$title. $description. Open Android settings." },
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(11.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(description, color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            }
            Text("OPEN →", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
        }
    }
}

@Composable
private fun AccessibleSettingsCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(11.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun StatusBadgeV07(label: String, active: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.background(if (active) CasperCyan.copy(alpha = 0.09f) else Color(0xFF101820), RoundedCornerShape(9.dp)).padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (active) "ONLINE" else "OFF", color = if (active) CasperCyan else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(label, color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
        }
    }
}
