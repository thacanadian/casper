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
import androidx.compose.runtime.LaunchedEffect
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
import com.casper.ai.BuildConfig
import com.casper.ai.assistant.AssistantScheduler
import com.casper.ai.core.CasperRuntime
import com.casper.ai.core.CasperStatus
import com.casper.ai.notifications.NotificationIntelligence
import com.casper.ai.presence.CasperPresenceService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private enum class Page(val label: String) {
    CORE("CORE"),
    BRIEFING("BRIEF"),
    MISSIONS("MISSIONS"),
    MEMORY("MEM"),
    ACTIVITY("TRACE"),
    SETTINGS("SYSTEM"),
}

@Composable
fun CasperApp(runtime: CasperRuntime, openBriefingRequest: MutableStateFlow<Boolean>, onChatGpt: () -> Unit = {}) {
    CasperTheme(runtime.preferences) {
        var page by remember { mutableStateOf(Page.CORE) }
        val openBriefing by openBriefingRequest.collectAsState()
        LaunchedEffect(openBriefing) {
            if (openBriefing) {
                page = Page.BRIEFING
                openBriefingRequest.value = false
            }
        }

        Box(Modifier.fillMaxSize().background(SpaceBlack)) {
            Column(Modifier.fillMaxSize()) {
                TopBar(runtime, page)
                Box(Modifier.weight(1f)) {
                    when (page) {
                        Page.CORE -> CorePage(runtime, onChatGpt)
                        Page.BRIEFING -> BriefingPage(runtime)
                        Page.MISSIONS -> MissionsPage(runtime)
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
private fun TopBar(runtime: CasperRuntime, page: Page) {
    val model by runtime.modelLabel.collectAsState()
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("CASPER", color = TextPrimary, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, fontSize = 16.sp)
            Text("${page.label} // PERSONAL OPERATING CORE", color = CasperCyanDim, fontSize = 9.sp, letterSpacing = 1.3.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(model.uppercase(), color = CasperCyan, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            Text("V${BuildConfig.VERSION_NAME} // PERSONAL NODE", color = Color(0xFF9C6FFF), fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun CorePage(runtime: CasperRuntime, onChatGpt: () -> Unit) {
    val scope = rememberCoroutineScope()
    val status by runtime.status.collectAsState()
    val speakReplies by runtime.preferences.speakReplies.collectAsState(initial = true)
    var input by remember { mutableStateOf("") }
    var transcript by remember { mutableStateOf("Say my name or tell me what you need.") }
    var partial by remember { mutableStateOf("") }
    var hasPending by remember { mutableStateOf(runtime.hasPendingAction()) }

    fun submit(text: String) {
        if (text.isBlank()) return
        input = ""
        partial = ""
        scope.launch {
            transcript = "YOU // ${text.trim()}"
            val response = withContext(Dispatchers.IO) { runtime.ask(text) }
            transcript = response
            hasPending = runtime.hasPendingAction()
            if (speakReplies) {
                runtime.setStatus(CasperStatus.SPEAKING)
                runtime.voice.speak(response) { runtime.setStatus(CasperStatus.IDLE) }
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Button(onClick = onChatGpt, modifier = Modifier.fillMaxWidth()) { Text("ChatGPT · connect / manage") }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
            CasperCore(status = status, modifier = Modifier.fillMaxSize())
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(status.name, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp)
                Text("CSPR-05", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            }
        }
        StatusStrip(runtime, status)
        Spacer(Modifier.height(12.dp))
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = PanelBlack), border = BorderStroke(1.dp, PanelEdge), shape = RoundedCornerShape(6.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text("LIVE RESPONSE", color = CasperCyanDim, fontSize = 9.sp, letterSpacing = 1.4.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(7.dp))
                Text(if (partial.isNotBlank()) partial else transcript, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
        AnimatedVisibility(hasPending) {
            Column(Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(8.dp))
                HudCard {
                    Text("CONFIRMATION ARMED", color = Color(0xFFFFC857), fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                    Text("CASPER is holding one external action. Say or type “confirm” to execute it, or cancel it here.", color = TextMuted, fontSize = 11.sp)
                    Button(onClick = {
                        runtime.cancelPendingAction()
                        hasPending = false
                        transcript = "Pending action cancelled."
                    }) { Text("CANCEL PENDING ACTION") }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Talk to CASPER…", color = TextMuted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit(input) }),
            )
            Button(onClick = { submit(input) }, colors = ButtonDefaults.buttonColors(containerColor = CasperCyan, contentColor = SpaceBlack), shape = RoundedCornerShape(5.dp)) { Text("SEND") }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                runtime.setStatus(CasperStatus.LISTENING)
                runtime.voice.listen(
                    onPartial = { partial = it },
                    onResult = { runtime.setStatus(CasperStatus.IDLE); submit(it) },
                    onError = { transcript = it; runtime.setStatus(CasperStatus.ERROR) },
                )
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = CasperCyan),
            border = BorderStroke(1.dp, CasperCyanDim),
            shape = RoundedCornerShape(5.dp),
        ) {
            Text("VOICE LINK // TAP TO SPEAK", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun StatusStrip(runtime: CasperRuntime, status: CasperStatus) {
    val assistantMode by runtime.preferences.assistantMode.collectAsState(initial = false)
    val wakeWord by runtime.preferences.wakeWordEnabled.collectAsState(initial = true)
    Row(Modifier.fillMaxWidth().border(1.dp, PanelEdge, RoundedCornerShape(4.dp)).padding(9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        HudMetric("CORE", if (status == CasperStatus.ERROR) "FAULT" else "ONLINE")
        HudMetric("PRESENCE", if (wakeWord) "ARMED" else "OFF")
        HudMetric("ASSIST", if (assistantMode) "ACTIVE" else "MANUAL")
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
private fun BriefingPage(runtime: CasperRuntime) {
    val scope = rememberCoroutineScope()
    var insights by remember { mutableStateOf(runtime.memory.recentInsights(20)) }
    var notifications by remember { mutableStateOf(runtime.memory.notificationsSince(System.currentTimeMillis() - 12L * 60L * 60L * 1000L, 80, true)) }
    var pulseStatus by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }

    fun refresh() {
        insights = runtime.memory.recentInsights(20)
        notifications = runtime.memory.notificationsSince(System.currentTimeMillis() - 12L * 60L * 60L * 1000L, 80, true)
    }

    val urgent = notifications.count { it.priority == "urgent" }
    val high = notifications.count { it.priority == "high" }
    val activeMissions = runtime.memory.listMissions("active", 50).size

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionHeader("CASPER BRIEFING", "What matters now, not another notification dump.")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MiniMetric("URGENT", urgent.toString(), Modifier.weight(1f))
            MiniMetric("HIGH", high.toString(), Modifier.weight(1f))
            MiniMetric("MISSIONS", activeMissions.toString(), Modifier.weight(1f))
            MiniMetric("INSIGHTS", insights.size.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !running,
                onClick = {
                    running = true
                    pulseStatus = "CASPER is checking signals…"
                    scope.launch {
                        val result = runtime.runAssistantPulse(background = false)
                        pulseStatus = if (result.created) result.body else result.reason
                        running = false
                        refresh()
                    }
                },
            ) { Text(if (running) "RUNNING…" else "RUN INTELLIGENCE PULSE") }
            Button(onClick = { refresh() }) { Text("REFRESH") }
        }
        if (pulseStatus.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            HudCard {
                Text("LIVE PULSE", color = Color(0xFF9C6FFF), fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Text(pulseStatus, color = TextPrimary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("PROACTIVE INSIGHTS", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(7.dp))
        if (insights.isEmpty()) {
            HudCard {
                Text("No proactive insights yet.", color = TextPrimary)
                Text("Enable Actual Assistant Mode or run an intelligence pulse. CASPER suppresses duplicate briefings when nothing changed.", color = TextMuted, fontSize = 11.sp)
            }
        } else {
            insights.forEach { insight ->
                HudCard(modifier = Modifier.clickable {
                    runtime.memory.markInsightSeen(insight.id)
                    refresh()
                }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(insight.priority.uppercase(), color = priorityColor(insight.priority), fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                        Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(insight.createdAt)), color = TextMuted, fontSize = 9.sp)
                    }
                    Text(insight.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(insight.body, color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp)
                    if (insight.seenAt == null) Text("UNREAD // TAP TO ACKNOWLEDGE", color = Color(0xFF9C6FFF), fontFamily = FontFamily.Monospace, fontSize = 8.sp)
                }
                Spacer(Modifier.height(7.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("PRIORITY NOTIFICATIONS · 12H", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(7.dp))
        val priorityRows = notifications
            .filter { NotificationIntelligence.priorityRank(it.priority) >= 3 }
            .sortedWith(compareByDescending<com.casper.ai.memory.NotificationRow> { NotificationIntelligence.priorityRank(it.priority) }.thenByDescending { it.postedAt })
            .take(12)
        if (priorityRows.isEmpty()) {
            HudCard { Text("No high-priority captured notifications in the last 12 hours.", color = TextMuted, fontSize = 11.sp) }
        } else {
            priorityRows.forEach { row ->
                HudCard {
                    Text("${row.priority.uppercase()} // ${row.appLabel ?: row.packageName}", color = priorityColor(row.priority), fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                    Text(row.title ?: "(no title)", color = TextPrimary, fontSize = 12.sp)
                    row.body?.takeIf(String::isNotBlank)?.let { Text(it.take(360), color = TextMuted, fontSize = 11.sp) }
                    Text("CASPER ID ${row.id}", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
                }
                Spacer(Modifier.height(7.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun MiniMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = PanelBlack), border = BorderStroke(1.dp, PanelEdge), shape = RoundedCornerShape(5.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = CasperCyan, fontWeight = FontWeight.Bold, fontSize = 18.sp, fontFamily = FontFamily.Monospace)
            Text(label, color = TextMuted, fontSize = 7.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun MissionsPage(runtime: CasperRuntime) {
    var filter by remember { mutableStateOf("active") }
    var rows by remember { mutableStateOf(runtime.memory.listMissions(filter, 50)) }
    var title by remember { mutableStateOf("") }
    var objective by remember { mutableStateOf("") }
    var priority by remember { mutableStateOf(2) }

    fun refresh() { rows = runtime.memory.listMissions(filter, 50) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionHeader("MISSION CONTROL", "Durable objectives CASPER keeps in context until you close them.")
        HudCard {
            Text("NEW MISSION", color = Color(0xFF9C6FFF), fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Title") })
            OutlinedTextField(objective, { objective = it }, Modifier.fillMaxWidth(), label = { Text("Objective") }, minLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("PRIORITY $priority", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Button(onClick = { priority = if (priority >= 5) 1 else priority + 1 }) { Text("CHANGE") }
                Button(enabled = title.isNotBlank() && objective.isNotBlank(), onClick = {
                    runtime.memory.addMission(title, objective, priority)
                    runtime.memory.logActivity("mission_created", "$title: $objective", "ok")
                    title = ""
                    objective = ""
                    priority = 2
                    refresh()
                }) { Text("ADD") }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("active", "paused", "completed", "cancelled", "all").forEach { status ->
                Button(onClick = { filter = status; rows = runtime.memory.listMissions(status, 50) }) { Text(status.uppercase()) }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (rows.isEmpty()) {
            HudCard { Text("No $filter missions.", color = TextMuted) }
        } else {
            rows.forEach { mission ->
                HudCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("MISSION ${mission.id} // P${mission.priority}", color = Color(0xFF9C6FFF), fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                        Text(mission.status.uppercase(), color = if (mission.status == "active") CasperCyan else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
                    }
                    Text(mission.title, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(mission.objective, color = TextMuted, fontSize = 12.sp)
                    mission.lastResult?.takeIf(String::isNotBlank)?.let { Text("LAST // $it", color = CasperCyanDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (mission.status != "active") Button(onClick = { runtime.memory.updateMissionStatus(mission.id, "active"); refresh() }) { Text("ACTIVATE") }
                        if (mission.status == "active") Button(onClick = { runtime.memory.updateMissionStatus(mission.id, "paused"); refresh() }) { Text("PAUSE") }
                        if (mission.status !in setOf("completed", "cancelled")) Button(onClick = { runtime.memory.updateMissionStatus(mission.id, "completed"); refresh() }) { Text("COMPLETE") }
                        if (mission.status !in setOf("completed", "cancelled")) Button(onClick = { runtime.memory.updateMissionStatus(mission.id, "cancelled"); refresh() }) { Text("CANCEL") }
                    }
                }
                Spacer(Modifier.height(7.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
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
        Spacer(Modifier.height(14.dp))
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
        Spacer(Modifier.height(14.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPage(runtime: CasperRuntime) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val assistantMode by runtime.preferences.assistantMode.collectAsState(initial = false)
    val urgentAlerts by runtime.preferences.urgentAssistantAlerts.collectAsState(initial = true)
    val tapToInterrupt by runtime.preferences.tapToInterrupt.collectAsState(initial = true)
    val pulseMinutes by runtime.preferences.assistantPulseMinutes.collectAsState(initial = 60)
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
        SettingToggle("ACTUAL ASSISTANT MODE", "Run battery-aware background intelligence pulses and surface only meaningful changes.", assistantMode) { enabled ->
            scope.launch {
                runtime.preferences.setAssistantMode(enabled)
                AssistantScheduler.sync(context, enabled, pulseMinutes, runImmediately = enabled)
            }
        }
        SettingToggle("URGENT ASSISTANT ALERTS", "Allow high/urgent CASPER briefings to appear as notifications. Never auto-executes gated writes.", urgentAlerts) {
            scope.launch { runtime.preferences.setUrgentAssistantAlerts(it) }
        }
        SettingToggle("TAP TO INTERRUPT", "While CASPER is speaking in the floating HUD, tap the core to cut in and talk immediately.", tapToInterrupt) {
            scope.launch { runtime.preferences.setTapToInterrupt(it) }
        }
        HudCard {
            Text("ASSISTANT PULSE", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text("Current background cadence: about every $pulseMinutes minutes. Android may batch background work to protect battery.", color = TextMuted, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(30, 60, 120, 240).forEach { minutes ->
                    Button(onClick = {
                        scope.launch {
                            runtime.preferences.setAssistantPulseMinutes(minutes)
                            if (assistantMode) AssistantScheduler.sync(context, true, minutes)
                        }
                    }) { Text(if (minutes < 60) "${minutes}M" else "${minutes / 60}H") }
                }
            }
            Button(onClick = { AssistantScheduler.runNow(context) }) { Text("RUN BACKGROUND PULSE NOW") }
        }
        Spacer(Modifier.height(8.dp))
        SettingToggle("SPEAK REPLIES", "Read CASPER responses aloud.", speakReplies) { scope.launch { runtime.preferences.setSpeakReplies(it) } }
        GoogleConnectionCard(runtime)
        Spacer(Modifier.height(8.dp))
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
        PermissionCard("NOTIFICATION INTELLIGENCE", "Capture, rank, search, summarize, and optionally dismiss notifications through CASPER.") { context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
        PermissionCard("DEVICE CONTROL", "Accessibility access enables grounded screen maps, semantic controls, exact taps/swipes, and navigation.") { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        PermissionCard("OVERLAY ACCESS", "Allows the floating CASPER conversation HUD to appear over other apps.") {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply { data = android.net.Uri.parse("package:${context.packageName}") })
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SettingToggle(title: String, description: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    HudCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text(description, color = TextMuted, fontSize = 11.sp)
            }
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
    Row(
        Modifier.fillMaxWidth().background(PanelBlack).border(1.dp, PanelEdge).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Page.entries.forEach { page ->
            val active = page == current
            Text(
                text = page.label,
                color = if (active) CasperCyan else TextMuted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.clickable { onSelect(page) }.padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
    }
}

private fun priorityColor(priority: String): Color = when (priority.lowercase()) {
    "urgent" -> Color(0xFFFF4FA3)
    "high" -> Color(0xFFFFC857)
    else -> CasperCyan
}
