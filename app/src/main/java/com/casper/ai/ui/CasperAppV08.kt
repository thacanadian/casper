package com.casper.ai.ui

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
import com.casper.ai.core.CasperRuntime
import kotlinx.coroutines.flow.MutableStateFlow

private enum class HubModeV08 { MIND, CONNECTIONS, SETTINGS }

/**
 * v0.8 is an additive shell. The entire v0.7 Hub and original Command Center remain available;
 * CASPER MIND is added as a first-class Hub surface instead of replacing an existing page.
 */
@Composable
fun CasperAppV08(
    runtime: CasperRuntime,
    openBriefingRequest: MutableStateFlow<Boolean>,
    openConnectionsRequest: MutableStateFlow<Boolean>,
    openMindRequest: MutableStateFlow<Boolean>,
) {
    var hubMode by remember { mutableStateOf<HubModeV08?>(null) }
    val model by runtime.modelLabel.collectAsState()

    LaunchedEffect(Unit) {
        openConnectionsRequest.collect { open ->
            if (open) {
                hubMode = HubModeV08.CONNECTIONS
                openConnectionsRequest.value = false
            }
        }
    }
    LaunchedEffect(Unit) {
        openMindRequest.collect { open ->
            if (open) {
                hubMode = HubModeV08.MIND
                openMindRequest.value = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        CasperApp(runtime = runtime, openBriefingRequest = openBriefingRequest)

        if (hubMode == null) {
            // Covers the legacy shell's old version plate without deleting/rebuilding that UI.
            Card(
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 10.dp),
                colors = CardDefaults.cardColors(containerColor = SpaceBlack),
                shape = RoundedCornerShape(5.dp),
            ) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.End) {
                    Text(model.uppercase(), color = CasperCyan, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
                    Text("V0.8 // MIND NODE", color = CasperPurple, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
                }
            }

            Card(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 58.dp)
                    .height(54.dp)
                    .clickable { hubMode = HubModeV08.MIND }
                    .semantics { contentDescription = "Open CASPER Mind, settings and connections" },
                colors = CardDefaults.cardColors(containerColor = CasperPurple),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                shape = RoundedCornerShape(17.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 15.dp).height(54.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("✦", color = Color.White, fontSize = 17.sp)
                    Text("HUB", color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }
        } else {
            Box(Modifier.fillMaxSize().background(SpaceBlack)) {
                Column(Modifier.fillMaxSize()) {
                    HubHeaderV08(
                        mode = hubMode!!,
                        onClose = { hubMode = null },
                        onMind = { hubMode = HubModeV08.MIND },
                        onConnections = { hubMode = HubModeV08.CONNECTIONS },
                        onSettings = { hubMode = HubModeV08.SETTINGS },
                    )
                    Box(Modifier.weight(1f)) {
                        when (hubMode) {
                            HubModeV08.MIND -> MindCenterPage(runtime)
                            HubModeV08.CONNECTIONS -> ConnectionsPage(runtime)
                            HubModeV08.SETTINGS -> SettingsPageV07(runtime) { hubMode = HubModeV08.CONNECTIONS }
                            null -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubHeaderV08(
    mode: HubModeV08,
    onClose: () -> Unit,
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
                Text("V0.8 // MIND + CONNECTIONS + SYSTEM", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HubTabV08("MIND", mode == HubModeV08.MIND, Modifier.weight(1f), onMind)
            HubTabV08("CONNECTIONS", mode == HubModeV08.CONNECTIONS, Modifier.weight(1.35f), onConnections)
            HubTabV08("SETTINGS", mode == HubModeV08.SETTINGS, Modifier.weight(1.15f), onSettings)
        }
    }
}

@Composable
private fun HubTabV08(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(46.dp).semantics { contentDescription = "CASPER Hub $label" },
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) CasperPurple else Color(0xFF0C151D),
            contentColor = if (selected) Color.White else TextMuted,
        ),
        border = if (selected) null else BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(9.dp),
    ) { Text(label, fontFamily = FontFamily.Monospace, fontSize = 9.sp) }
}
