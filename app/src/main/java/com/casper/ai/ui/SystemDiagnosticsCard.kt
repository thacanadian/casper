package com.casper.ai.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import com.casper.ai.security.SecretStore
import com.casper.ai.services.CasperAccessibilityService

@Composable
fun SystemDiagnosticsCard(runtime: CasperRuntime) {
    val context = LocalContext.current
    var refreshCounter by remember { mutableStateOf(0) }
    val modelPath by runtime.modelManager.modelPath.collectAsState()

    val rows = remember(refreshCounter, modelPath) {
        buildDiagnostics(context, runtime, modelPath)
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
                Text("SYSTEM DIAGNOSTICS", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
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
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(onClick = { refreshCounter++ }) { Text("REFRESH") }
                Button(onClick = {
                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("BATTERY") }
            }
            Text(
                "Optional account links can stay in SETUP without blocking the rest of CASPER. Use the Connections Hub for account authorization and this panel for troubleshooting.",
                color = TextMuted,
                fontSize = 10.sp,
            )
        }
    }
}

private data class DiagnosticRow(val label: String, val ready: Boolean, val detail: String = "")

private fun buildDiagnostics(context: Context, runtime: CasperRuntime, modelPath: String?): List<DiagnosticRow> {
    val secrets = SecretStore(context.applicationContext)
    val google = GoogleSessionStore(context.applicationContext)
    val config = ConnectionConfigStore(context.applicationContext)
    val power = context.getSystemService(PowerManager::class.java)
    val notificationAccess = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    val accessibility = isAccessibilityEnabled(context)
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val overlay = Settings.canDrawOverlays(context)
    val batteryExempt = power?.isIgnoringBatteryOptimizations(context.packageName) == true
    val voice = runtime.voice.voiceProfile()
    val mind = runtime.mind.health()
    val conversation = runtime.memory.conversationHealth()

    return listOf(
        DiagnosticRow("CASPER Mind", true, "${mind.currentFacts} current facts · ${mind.entities} entities · ${mind.corrections} corrections · ${conversation.messagesLast24h} messages/24h"),
        DiagnosticRow("Microphone", mic, if (mic) "Wake / voice input permitted" else "Grant microphone permission"),
        DiagnosticRow("CASPER Voice", voice != null, voice?.let { "${it.locale} · ${if (it.networkRequired) "network" else "local"} · ${it.voiceName}" } ?: "Android TTS initializing"),
        DiagnosticRow("CASPER Presence overlay", overlay, if (overlay) "Floating conversation HUD permitted" else "Enable Draw over other apps"),
        DiagnosticRow("Device Control", accessibility, if (accessibility) "Screen maps + semantic/gesture controls available" else "Enable CASPER Accessibility Service"),
        DiagnosticRow("Notification Intelligence", notificationAccess, if (notificationAccess) "Capture, digest, dismiss, and supported direct replies available" else "Enable notification access"),
        DiagnosticRow("Wake core", WakeWordModelManager(context.applicationContext).isInstalled(), "Local `Casper` keyword model"),
        DiagnosticRow("Local reasoning core", !modelPath.isNullOrBlank(), if (modelPath.isNullOrBlank()) "Install Lite or Full local brain" else "${runtime.modelManager.modelSizeBytes() / (1024 * 1024)} MB installed"),
        DiagnosticRow("Google / Gmail", google.hasFullCapability(), if (google.hasFullCapability()) google.session()?.accountEmail.orEmpty() else if (google.hasReadAccess()) "Reconnect to approve current scopes" else "Connect from Connections Hub"),
        DiagnosticRow("GitHub", secrets.has(SecretStore.GITHUB_TOKEN), if (secrets.has(SecretStore.GITHUB_TOKEN)) "Encrypted OAuth/PAT token available" else if (config.githubClientId.isNotBlank()) "OAuth app ready · tap Connect" else "Provision OAuth Client ID or use advanced PAT"),
        DiagnosticRow("Monday.com", secrets.has(SecretStore.MONDAY_API_TOKEN), if (secrets.has(SecretStore.MONDAY_API_TOKEN)) "Encrypted connection token available" else "Connect from Connections Hub"),
        DiagnosticRow("OAuth Relay", config.oauthBrokerBaseUrl.startsWith("https://"), if (config.oauthBrokerBaseUrl.startsWith("https://")) "Broker ready for secret-backed providers" else "Optional · needed for Monday OAuth / Microsoft / Spotify"),
        DiagnosticRow("Microsoft 365", secrets.has(SecretStore.MICROSOFT_ACCESS_TOKEN), "Optional account link"),
        DiagnosticRow("Spotify", secrets.has(SecretStore.SPOTIFY_ACCESS_TOKEN), "Optional account link"),
        DiagnosticRow("Battery exemption", batteryExempt, if (batteryExempt) "Android is not optimizing CASPER" else "Optional · test background reliability first"),
    )
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val target = ComponentName(context, CasperAccessibilityService::class.java).flattenToString()
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    return enabled.split(':').any { it.equals(target, ignoreCase = true) }
}

private val PurpleDiagnostic = androidx.compose.ui.graphics.Color(0xFF9C6FFF)
