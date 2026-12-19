package com.casper.ai.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.casper.ai.connections.ConnectionConfigStore
import com.casper.ai.core.CasperRuntime
import com.casper.ai.google.GoogleSessionStore
import com.casper.ai.memory.conversationHealth
import com.casper.ai.presence.WakeWordModelManager
import com.casper.ai.research.ResearchClient
import com.casper.ai.security.SecretStore
import com.casper.ai.services.CasperAccessibilityService
import com.casper.ai.settings.AccessibilityControlPreferences
import com.casper.ai.voicemail.VoicemailToolExecutor

@Composable
fun SystemDiagnosticsCard(runtime: CasperRuntime) {
    val context = LocalContext.current
    val accessControls = remember { AccessibilityControlPreferences(context.applicationContext) }
    var refreshCounter by remember { mutableStateOf(0) }
    val modelPath by runtime.modelManager.modelPath.collectAsState()
    val experimentalLocalBrain by runtime.preferences.experimentalLocalBrain.collectAsState(initial = false)
    val modelLabel by runtime.modelLabel.collectAsState()

    var screenAwareness by remember(refreshCounter) { mutableStateOf(accessControls.screenAwareness) }
    var semanticTaps by remember(refreshCounter) { mutableStateOf(accessControls.semanticTaps) }
    var gestures by remember(refreshCounter) { mutableStateOf(accessControls.gestureControl) }
    var textEntry by remember(refreshCounter) { mutableStateOf(accessControls.textEntry) }
    var globalNav by remember(refreshCounter) { mutableStateOf(accessControls.globalNavigation) }
    var sensitiveProtection by remember(refreshCounter) { mutableStateOf(accessControls.protectSensitiveFields) }
    var detailedMaps by remember(refreshCounter) { mutableStateOf(accessControls.detailedScreenMaps) }

    val rows = remember(refreshCounter, modelPath, experimentalLocalBrain, modelLabel) {
        buildDiagnostics(context, runtime, modelPath, experimentalLocalBrain, modelLabel)
    }
    val ready = rows.count { it.ready }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(11.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("SYSTEM DIAGNOSTICS // V0.10.1", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text("$ready/${rows.size} READY", color = if (ready == rows.size) CasperCyan else PurpleDiagnostic, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            }
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(row.label, color = TextPrimary, fontSize = 12.sp)
                        if (row.detail.isNotBlank()) Text(row.detail, color = TextMuted, fontSize = 10.sp)
                    }
                    Text(if (row.ready) "ONLINE" else "SETUP", color = if (row.ready) CasperCyan else SignalPink, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
                }
            }

            Text("ACCESSIBILITY CONTROLS", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text("Fine-grained switches sit below Android's main Accessibility Service permission. Turning one off blocks that class of CASPER device action without disabling everything else.", color = TextMuted, fontSize = 10.sp, lineHeight = 15.sp)
            AccessibilityToggle("SCREEN AWARENESS", "Read visible text and build live UI maps.", screenAwareness) {
                screenAwareness = it; accessControls.screenAwareness = it
            }
            AccessibilityToggle("SEMANTIC TAPS", "Tap controls by visible label/content description.", semanticTaps) {
                semanticTaps = it; accessControls.semanticTaps = it
            }
            AccessibilityToggle("GESTURES", "Scrolling, coordinate taps and swipe gestures.", gestures) {
                gestures = it; accessControls.gestureControl = it
            }
            AccessibilityToggle("TEXT ENTRY", "Allow CASPER to fill editable fields when permitted.", textEntry) {
                textEntry = it; accessControls.textEntry = it
            }
            AccessibilityToggle("GLOBAL NAVIGATION", "Home, Back and Recents accessibility actions.", globalNav) {
                globalNav = it; accessControls.globalNavigation = it
            }
            AccessibilityToggle("PROTECT SENSITIVE FIELDS", "Mask password fields from screen context and refuse automated typing into them.", sensitiveProtection) {
                sensitiveProtection = it; accessControls.protectSensitiveFields = it
            }
            AccessibilityToggle("DETAILED SCREEN MAPS", "Expose more visible controls to Handle It; off uses a smaller map for speed/privacy.", detailedMaps) {
                detailedMaps = it; accessControls.detailedScreenMaps = it
            }

            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(onClick = { refreshCounter++ }) { Text("REFRESH") }
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("ANDROID ACCESS") }
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("BATTERY") }
            }
            Text(
                "Existing credentials, memory and CASPER settings are separate from these controls and are not modified here.",
                color = TextMuted,
                fontSize = 10.sp,
            )
        }
    }
}

@Composable
private fun AccessibilityToggle(title: String, detail: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 11.sp)
            Text(detail, color = TextMuted, fontSize = 9.sp, lineHeight = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

private data class DiagnosticRow(val label: String, val ready: Boolean, val detail: String = "")

private fun buildDiagnostics(
    context: Context,
    runtime: CasperRuntime,
    modelPath: String?,
    experimentalLocalBrain: Boolean,
    modelLabel: String,
): List<DiagnosticRow> {
    val secrets = SecretStore(context.applicationContext)
    val google = GoogleSessionStore(context.applicationContext)
    val config = ConnectionConfigStore(context.applicationContext)
    val research = ResearchClient(secrets)
    val power = context.getSystemService(PowerManager::class.java)
    val notificationAccess = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    val accessibility = isAccessibilityEnabled(context)
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val overlay = Settings.canDrawOverlays(context)
    val batteryExempt = power?.isIgnoringBatteryOptimizations(context.packageName) == true
    val voice = runtime.voice.voiceProfile()
    val mind = runtime.mind.health()
    val conversation = runtime.memory.conversationHealth()
    val internet = validatedInternet(context)
    val voicemail = VoicemailToolExecutor(context.applicationContext, runtime.memory)
    val voicemailReady = voicemail.preferences.enabled && (voicemail.hasNativeReadAccess() || accessibility || notificationAccess)
    val voicemailDetail = when {
        voicemail.hasNativeReadAccess() && voicemail.hasNativeWriteAccess() -> "Direct provider read/write · safe batch trash available"
        voicemail.hasNativeReadAccess() -> "Direct provider read-only · summaries/transcription available"
        accessibility -> "Phone UI transcript fallback · direct voicemail provider permission not granted"
        notificationAccess -> "Notification fallback only · enable Device Control for visual voicemail"
        else -> "Enable Device Control or notification access"
    }

    return listOf(
        DiagnosticRow("Network", internet, if (internet) "Android reports validated internet access" else "No validated internet route reported by Android"),
        DiagnosticRow("Live Web Search", research.hasSearchProvider(), if (research.hasSearchProvider()) "${research.searchProviderLabel()} search configured" else "Safe Brain can still use keyless Wikipedia fallback; add Tavily/Brave for broader live search"),
        DiagnosticRow("CASPER Mind", true, "${mind.currentFacts} current facts · ${mind.entities} entities · ${mind.corrections} corrections · ${conversation.messagesLast24h} messages/24h"),
        DiagnosticRow("Microphone", mic, if (mic) "Wake / voice input permitted" else "Grant microphone permission"),
        DiagnosticRow("CASPER Voice", voice != null, voice?.let { "${it.locale} · ${if (it.networkRequired) "network" else "local"} · ${it.preset} · ${it.voiceName}" } ?: "Android TTS initializing"),
        DiagnosticRow("CASPER Presence overlay", overlay, if (overlay) "Commander listening/thinking/executing HUD permitted" else "Enable Draw over other apps"),
        DiagnosticRow("Device Control", accessibility, if (accessibility) "Accessibility service connected; granular controls available below" else "Enable CASPER Accessibility Service"),
        DiagnosticRow("Notification Intelligence", notificationAccess, if (notificationAccess) "Priority triage, digest, dismissal, action hints and supported direct replies available" else "Enable notification access"),
        DiagnosticRow("Voicemail Intelligence", voicemailReady, voicemailDetail),
        DiagnosticRow("Wake core", WakeWordModelManager(context.applicationContext).isInstalled(), "Local `Casper` keyword model"),
        DiagnosticRow("Reasoning safety", true, "$modelLabel · ${if (experimentalLocalBrain) "EXPERIMENTAL native inference enabled" else "Safe Brain default"}"),
        DiagnosticRow("Local model file", !modelPath.isNullOrBlank(), if (modelPath.isNullOrBlank()) "Optional: install Lite or Full local brain" else "${runtime.modelManager.modelSizeBytes() / (1024 * 1024)} MB preserved on disk${if (!experimentalLocalBrain) " · parked, not loaded" else " · experimental load requested"}"),
        DiagnosticRow("Google / Gmail", google.hasFullCapability(), if (google.hasFullCapability()) google.session()?.accountEmail.orEmpty() else if (google.hasReadAccess()) "Reconnect to approve current scopes" else "Connect from Connections Hub"),
        DiagnosticRow("GitHub", secrets.has(SecretStore.GITHUB_TOKEN), if (secrets.has(SecretStore.GITHUB_TOKEN)) "Encrypted OAuth token available" else "CASPER OAuth app is pre-provisioned · tap Connect"),
        DiagnosticRow("Monday.com", secrets.has(SecretStore.MONDAY_API_TOKEN), if (secrets.has(SecretStore.MONDAY_API_TOKEN)) "Encrypted connection token available" else "Connect/token setup required"),
        DiagnosticRow("OAuth Relay", config.oauthBrokerBaseUrl.startsWith("https://"), if (config.oauthBrokerBaseUrl.startsWith("https://")) "Broker ready for Monday/Microsoft and future secret-backed providers" else "Optional for Spotify; still needed for Monday OAuth / Microsoft"),
        DiagnosticRow("Microsoft 365", secrets.has(SecretStore.MICROSOFT_ACCESS_TOKEN), if (config.microsoftClientId.isNotBlank()) "Client ID configured · authorization still pending" else "Optional account link"),
        DiagnosticRow("Spotify", secrets.has(SecretStore.SPOTIFY_ACCESS_TOKEN), if (secrets.has(SecretStore.SPOTIFY_ACCESS_TOKEN)) "Native PKCE token available" else if (config.spotifyClientId.isNotBlank()) "Client ID configured · tap Spotify Connect" else "Add Spotify Client ID in Connections → More Setup"),
        DiagnosticRow("Battery exemption", batteryExempt, if (batteryExempt) "Android is not optimizing CASPER" else "Optional · test background reliability first"),
    )
}

private fun validatedInternet(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val target = ComponentName(context, CasperAccessibilityService::class.java).flattenToString()
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    return enabled.split(':').any { it.equals(target, ignoreCase = true) }
}

private val PurpleDiagnostic = androidx.compose.ui.graphics.Color(0xFF9C6FFF)
