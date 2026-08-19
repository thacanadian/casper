package com.casper.ai.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.casper.ai.core.CasperRuntime
import com.casper.ai.core.CasperStatus
import com.casper.ai.presence.CasperPresenceService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private enum class Page { CORE, MEMORY, ACTIVITY, SETTINGS }

@Composable
fun CasperApp(runtime: CasperRuntime) {
    CasperTheme {
        var page by remember { mutableStateOf(Page.CORE) }
        Box(Modifier.fillMaxSize().background(SpaceBlack)) {
            Column(Modifier.fillMaxSize()) {
                TopBar(runtime)
                Box(Modifier.weight(1f)) {
                    when (page) {
                        Page.CORE -> CorePage(runtime)
                        Page.MEMORY -> MemoryPage(runtime)
                        Page.ACTIVITY -> ActivityPage(runtime)
                        Page.SETTINGS -> SettingsPage(runtime)
                    }
                }
                BottomNav(page) { page = it }
            }
        }
    }
}

@Composable
private fun TopBar(runtime: CasperRuntime) {
    val model by runtime.modelLabel.collectAsState()
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("CASPER", color = TextPrimary, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, fontSize = 16.sp)
            Text("COGNITIVE OPERATIONS CORE", color = CasperCyanDim, fontSize = 9.sp, letterSpacing = 1.5.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(model.uppercase(), color = CasperCyan, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text("LOCAL NODE // ANDROID", color = TextMuted, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun CorePage(runtime: CasperRuntime) {
    val scope = rememberCoroutineScope()
    val status by runtime.status.collectAsState()
    val speakReplies by runtime.preferences.speakReplies.collectAsState(initial = true)
    var input by remember { mutableStateOf("") }
    var transcript by remember { mutableStateOf("Say my name or tell me what you need.") }
    var partial by remember { mutableStateOf("") }

    fun submit(text: String) {
        if (text.isBlank()) return
        input = ""
        partial = ""
        scope.launch {
            transcript = "YOU // ${text.trim()}"
            val response = withContext(Dispatchers.IO) { runtime.ask(text) }
            transcript = response
            if (speakReplies) {
                runtime.setStatus(CasperStatus.SPEAKING)
                runtime.voice.speak(response)
                runtime.setStatus(CasperStatus.IDLE)
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(8.dp))
        Box(Modifier.size(310.dp), contentAlignment = Alignment.Center) {
            CasperCore(status = status, modifier = Modifier.fillMaxSize())
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(status.name, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp)
                Text("CSPR-01", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            }
        }
        StatusStrip(status)
        Spacer(Modifier.height(14.dp))
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PanelBlack), border = BorderStroke(1.dp, PanelEdge), shape = RoundedCornerShape(6.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("LIVE RESPONSE", color = CasperCyanDim, fontSize = 9.sp, letterSpacing = 1.4.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(7.dp))
                Text(if (partial.isNotBlank()) partial else transcript, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), singleLine = true, placeholder = { Text("Talk to CASPER…", color = TextMuted) }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { submit(input) }))
            Button(onClick = { submit(input) }, colors = ButtonDefaults.buttonColors(containerColor = CasperCyan, contentColor = SpaceBlack), shape = RoundedCornerShape(5.dp)) { Text("SEND") }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            runtime.setStatus(CasperStatus.LISTENING)
            runtime.voice.listen(onPartial = { partial = it }, onResult = { runtime.setStatus(CasperStatus.IDLE); submit(it) }, onError = { transcript = it; runtime.setStatus(CasperStatus.ERROR) })
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = CasperCyan), border = BorderStroke(1.dp, CasperCyanDim), shape = RoundedCornerShape(5.dp)) {
            Text("VOICE LINK // TAP TO SPEAK", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
}

@Composable
private fun StatusStrip(status: CasperStatus) {
    Row(Modifier.fillMaxWidth().border(1.dp, PanelEdge, RoundedCornerShape(4.dp)).padding(9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        HudMetric("CORE", if (status == CasperStatus.ERROR) "FAULT" else "ONLINE")
        HudMetric("LINK", "LOCAL")
        HudMetric("MEM", "ACTIVE")
        HudMetric("TOOLS", "ARMED")
    }
}

@Composable
private fun HudMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = TextMuted, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        Text(value, color = CasperCyan, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun MemoryPage(runtime: CasperRuntime) {
    var rows by remember { mutableStateOf(runtime.memory.recentMemories()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionHeader("MEMORY VAULT", "Temporary memory expires after 14 days unless promoted.")
        rows.forEach { row ->
            HudCard {
                Text(row.category.uppercase(), color = if (row.category == "permanent") SignalPink else CasperCyan, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                Text(row.content, color = TextPrimary, fontSize = 13.sp)
            }
            Spacer(Modifier.height(7.dp))
        }
        Button(onClick = { runtime.memory.cleanupExpired(); rows = runtime.memory.recentMemories() }) { Text("CLEAN EXPIRED") }
    }
}

@Composable
private fun ActivityPage(runtime: CasperRuntime) {
    var rows by remember { mutableStateOf(runtime.memory.recentActivity()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionHeader("ACTIVITY TRACE", "Everything CASPER does should be auditable.")
        rows.forEach { row ->
            HudCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(row.action.uppercase(), color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                    Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(row.createdAt)), color = TextMuted, fontSize = 9.sp)
                }
                Text(row.detail, color = TextPrimary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(7.dp))
        }
        Button(onClick = { rows = runtime.memory.recentActivity() }) { Text("REFRESH") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPage(runtime: CasperRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val assistantMode by runtime.preferences.assistantMode.collectAsState(initial = false)
    val speakReplies by runtime.preferences.speakReplies.collectAsState(initial = true)
    val wakeWordEnabled by runtime.preferences.wakeWordEnabled.collectAsState(initial = true)
    val modelPath by runtime.modelManager.modelPath.collectAsState()
    var modelMessage by remember { mutableStateOf("") }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val result = runtime.modelManager.importModel(uri)
                modelMessage = result.fold(onSuccess = { "Imported ${it.length() / (1024 * 1024)} MB local core." }, onFailure = { "Model import failed: ${it.message}" })
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionHeader("SYSTEM CONFIG", "High autonomy, explicit permissions, full audit trail.")
        SettingToggle("CASPER PRESENCE", "Listen locally for ‘Casper’ / ‘Hey Casper’ while enabled.", wakeWordEnabled) { enabled ->
            scope.launch { runtime.preferences.setWakeWordEnabled(enabled) }
            val serviceIntent = Intent(context, CasperPresenceService::class.java)
            if (enabled) {
                ContextCompat.startForegroundService(context, serviceIntent.setAction(CasperPresenceService.ACTION_START))
            } else {
                context.stopService(serviceIntent)
            }
        }
        SettingToggle("ACTUAL ASSISTANT MODE", "Allow proactive background intelligence when supported.", assistantMode) { scope.launch { runtime.preferences.setAssistantMode(it) } }
        SettingToggle("SPEAK REPLIES", "Read CASPER responses aloud.", speakReplies) { scope.launch { runtime.preferences.setSpeakReplies(it) } }
        ResearchSettingsCard(runtime)
        Spacer(Modifier.height(8.dp))
        HudCard {
            Text("LOCAL INTELLIGENCE", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(if (modelPath == null) "No .litertlm model installed" else "Model installed: ${runtime.modelManager.modelSizeBytes() / (1024 * 1024)} MB", color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { modelPicker.launch(arrayOf("application/octet-stream", "*/*")) }) { Text("IMPORT MODEL") }
                AnimatedVisibility(modelPath != null) { Button(onClick = { runtime.modelManager.deleteModel() }) { Text("REMOVE") } }
            }
            if (modelMessage.isNotBlank()) Text(modelMessage, color = TextMuted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(8.dp))
        PermissionCard("NOTIFICATION INTELLIGENCE", "Lets CASPER capture and summarize incoming notifications.") { context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
        PermissionCard("DEVICE CONTROL", "Accessibility access enables screen context and semantic controls.") { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        PermissionCard("OVERLAY ACCESS", "Allows the floating CASPER wake/core interface to appear over other apps.") {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply { data = android.net.Uri.parse("package:${context.packageName}") })
        }
    }
}

@Composable
private fun SettingToggle(title: String, description: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    HudCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp); Text(description, color = TextMuted, fontSize = 11.sp) }
            Switch(checked = checked, onCheckedChange = onChecked)
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun PermissionCard(title: String, description: String, onClick: () -> Unit) {
    HudCard(modifier = Modifier.clickable(onClick = onClick)) {
        Text(title, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Text(description, color = TextMuted, fontSize = 11.sp)
        Text("OPEN SYSTEM SETTINGS →", color = SignalPink, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun HudCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier = modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PanelBlack), border = BorderStroke(1.dp, PanelEdge), shape = RoundedCornerShape(5.dp)) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { content() }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 15.sp)
    Text(subtitle, color = TextMuted, fontSize = 11.sp)
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun BottomNav(current: Page, onSelect: (Page) -> Unit) {
    Row(Modifier.fillMaxWidth().background(PanelBlack).border(1.dp, PanelEdge).padding(6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        Page.entries.forEach { page ->
            val active = page == current
            Text(text = page.name, color = if (active) CasperCyan else TextMuted, fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable { onSelect(page) }.padding(horizontal = 10.dp, vertical = 9.dp))
        }
    }
}
