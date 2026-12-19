package com.casper.ai.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.BuildConfig
import com.casper.ai.core.CasperRuntime
import com.casper.ai.settings.AssistantModeLevel
import kotlinx.coroutines.flow.MutableStateFlow

private enum class HubModeV09 { CHATGPT, ASSISTANT, MIND, CONNECTIONS, SETTINGS }

/**
 * v0.9 remains additive: original Command Center + v0.8 Mind + v0.7 Connections/Settings all stay
 * compiled and accessible, with a new first-class Assistant Center and connection expansion layer.
 */
@Composable
fun CasperAppV09(
    runtime: CasperRuntime,
    openBriefingRequest: MutableStateFlow<Boolean>,
    openConnectionsRequest: MutableStateFlow<Boolean>,
    openMindRequest: MutableStateFlow<Boolean>,
) {
    var hubMode by remember { mutableStateOf<HubModeV09?>(null) }
    val model by runtime.modelLabel.collectAsState()
    val assistantMode by runtime.preferences.assistantModeLevel.collectAsState(initial = AssistantModeLevel.ASK_ONLY)

    LaunchedEffect(Unit) {
        openConnectionsRequest.collect { open ->
            if (open) {
                hubMode = HubModeV09.CONNECTIONS
                openConnectionsRequest.value = false
            }
        }
    }
    LaunchedEffect(Unit) {
        openMindRequest.collect { open ->
            if (open) {
                hubMode = HubModeV09.MIND
                openMindRequest.value = false
            }
        }
    }

    BackHandler(enabled = hubMode != null) { hubMode = null }

    OperationalBootGate(
        runtime = runtime,
        onOpenConnections = { hubMode = HubModeV09.CONNECTIONS },
        bypass = hubMode != null,
    ) {
        Box(Modifier.fillMaxSize()) {
        // Preserve the entire legacy command-center shell underneath the Hub.
        CasperApp(runtime = runtime, openBriefingRequest = openBriefingRequest, onChatGpt = { hubMode = HubModeV09.CHATGPT })

        if (hubMode == null) {
            Card(
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 10.dp),
                colors = CardDefaults.cardColors(containerColor = SpaceBlack),
                shape = RoundedCornerShape(5.dp),
            ) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.End) {
                    Text(model.uppercase(), color = CasperCyan, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
                    Text("V${BuildConfig.VERSION_NAME} // ${assistantMode.label.uppercase()}", color = CasperPurple, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
                }
            }

            Card(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 58.dp)
                    .height(56.dp)
                    .clickable { hubMode = HubModeV09.ASSISTANT }
                    .semantics { contentDescription = "Open CASPER Assistant Hub" },
                colors = CardDefaults.cardColors(containerColor = CasperPurple),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                shape = RoundedCornerShape(18.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 15.dp).height(56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("✦", color = Color.White, fontSize = 18.sp)
                    Column {
                        Text("CASPER", color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                        Text(assistantMode.label.uppercase(), color = Color.White.copy(alpha = 0.72f), fontFamily = FontFamily.Monospace, fontSize = 7.sp)
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxSize().background(SpaceBlack)) {
                Column(Modifier.fillMaxSize()) {
                    HubHeaderV09(
                        mode = hubMode!!,
                        assistantMode = assistantMode,
                        onClose = { hubMode = null },
                        onChatGpt = { hubMode = HubModeV09.CHATGPT },
                        onAssistant = { hubMode = HubModeV09.ASSISTANT },
                        onMind = { hubMode = HubModeV09.MIND },
                        onConnections = { hubMode = HubModeV09.CONNECTIONS },
                        onSettings = { hubMode = HubModeV09.SETTINGS },
                    )
                    Box(Modifier.weight(1f)) {
                        when (hubMode) {
                            HubModeV09.CHATGPT -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { ChatGptConnectionCard(runtime) }
                            HubModeV09.ASSISTANT -> AssistantCenterPageV09(runtime)
                            HubModeV09.MIND -> MindCenterPage(runtime)
                            HubModeV09.CONNECTIONS -> ConnectionsPageV09(runtime)
                            HubModeV09.SETTINGS -> SettingsPageV07(runtime) { hubMode = HubModeV09.CONNECTIONS }
                            null -> Unit
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun HubHeaderV09(
    mode: HubModeV09,
    assistantMode: AssistantModeLevel,
    onClose: () -> Unit,
    onChatGpt: () -> Unit,
    onAssistant: () -> Unit,
    onMind: () -> Unit,
    onConnections: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(PanelBlack).padding(horizontal = 12.dp, vertical = 9.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onClose,
                modifier = Modifier.height(44.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = TextPrimary),
                border = BorderStroke(1.dp, PanelEdge),
                shape = RoundedCornerShape(9.dp),
            ) { Text("← BACK") }
            Column(Modifier.weight(1f)) {
                Text("CASPER HUB", color = TextPrimary, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 14.sp)
                Text("V${BuildConfig.VERSION_NAME} // REAL ASSISTANT · ${assistantMode.label.uppercase()}", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HubTabV09("CHATGPT", mode == HubModeV09.CHATGPT, onChatGpt)
            HubTabV09("ASSISTANT", mode == HubModeV09.ASSISTANT, onAssistant)
            HubTabV09("MIND", mode == HubModeV09.MIND, onMind)
            HubTabV09("CONNECTIONS", mode == HubModeV09.CONNECTIONS, onConnections)
            HubTabV09("SETTINGS", mode == HubModeV09.SETTINGS, onSettings)
        }
    }
}

@Composable
private fun HubTabV09(label: String, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.height(46.dp).semantics { contentDescription = "CASPER Hub $label" },
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) CasperPurple else Color(0xFF0C151D),
            contentColor = if (selected) Color.White else TextMuted,
        ),
        border = if (selected) null else BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(9.dp),
    ) { Text(label, fontFamily = FontFamily.Monospace, fontSize = 9.sp) }
}
