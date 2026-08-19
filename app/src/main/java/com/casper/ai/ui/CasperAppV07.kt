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

private enum class HubMode { CONNECTIONS, SETTINGS }

/**
 * Additive v0.7 shell around the existing Command Center. The original CASPER UI stays intact;
 * this adds a persistent, large settings/connection launcher and a cleaner full-screen hub above
 * it. That lets us improve accessibility without ripping apart the interface the user already
 * likes.
 */
@Composable
fun CasperAppV07(
    runtime: CasperRuntime,
    openBriefingRequest: MutableStateFlow<Boolean>,
    openConnectionsRequest: MutableStateFlow<Boolean>,
) {
    var hubMode by remember { mutableStateOf<HubMode?>(null) }

    LaunchedEffect(Unit) {
        openConnectionsRequest.collect { open ->
            if (open) {
                hubMode = HubMode.CONNECTIONS
                openConnectionsRequest.value = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        CasperApp(runtime = runtime, openBriefingRequest = openBriefingRequest)

        if (hubMode == null) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 58.dp)
                    .height(52.dp)
                    .clickable { hubMode = HubMode.SETTINGS }
                    .semantics { contentDescription = "Open CASPER settings and connections" },
                colors = CardDefaults.cardColors(containerColor = CasperPurple),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                shape = RoundedCornerShape(16.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 15.dp).height(52.dp),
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
                    HubHeader(
                        mode = hubMode!!,
                        onClose = { hubMode = null },
                        onConnections = { hubMode = HubMode.CONNECTIONS },
                        onSettings = { hubMode = HubMode.SETTINGS },
                    )
                    Box(Modifier.weight(1f)) {
                        when (hubMode) {
                            HubMode.CONNECTIONS -> ConnectionsPage(runtime)
                            HubMode.SETTINGS -> SettingsPageV07(runtime) { hubMode = HubMode.CONNECTIONS }
                            null -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubHeader(
    mode: HubMode,
    onClose: () -> Unit,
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
                Text("V0.7 // CONNECTIONS + SYSTEM", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HubTab("CONNECTIONS", mode == HubMode.CONNECTIONS, Modifier.weight(1f), onConnections)
            HubTab("SETTINGS", mode == HubMode.SETTINGS, Modifier.weight(1f), onSettings)
        }
    }
}

@Composable
private fun HubTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) CasperPurple else Color(0xFF0C151D),
            contentColor = if (selected) Color.White else TextMuted,
        ),
        border = if (selected) null else BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(9.dp),
    ) { Text(label, fontFamily = FontFamily.Monospace, fontSize = 10.sp) }
}
