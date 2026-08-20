package com.casper.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.assistant.AssistantScheduler
import com.casper.ai.core.CasperRuntime
import com.casper.ai.settings.AssistantModeLevel
import kotlinx.coroutines.launch

@Composable
fun AssistantCenterPageV09(runtime: CasperRuntime) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val mode by runtime.preferences.assistantModeLevel.collectAsState(initial = AssistantModeLevel.ASK_ONLY)
    val pulseMinutes by runtime.preferences.assistantPulseMinutes.collectAsState(initial = 60)
    val dailyEnabled by runtime.preferences.dailyBriefEnabled.collectAsState(initial = true)
    val dailyHour by runtime.preferences.dailyBriefHour.collectAsState(initial = 7)
    val urgentAlerts by runtime.preferences.urgentAssistantAlerts.collectAsState(initial = true)
    val experimentalLocalBrain by runtime.preferences.experimentalLocalBrain.collectAsState(initial = false)
    val modelPath by runtime.modelManager.modelPath.collectAsState()
    val modelLabel by runtime.modelLabel.collectAsState()
    var message by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("ACTUAL ASSISTANT", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = 1.3.sp)
        Text("How much initiative CASPER is allowed to take. Sensitive, destructive and financial boundaries stay protected in every mode.", color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp)

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PanelBlack),
            border = BorderStroke(1.dp, CasperPurple.copy(alpha = 0.5f)),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("ASSISTANT MODE // ${mode.label.uppercase()}", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    AssistantModeLevel.entries.forEach { option ->
                        Button(
                            onClick = {
                                scope.launch {
                                    runtime.preferences.setAssistantModeLevel(option)
                                    AssistantScheduler.sync(context, option.proactive, pulseMinutes, runImmediately = option.proactive)
                                    message = "CASPER mode changed to ${option.label}."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (option == mode) CasperPurple else Color(0xFF101A22),
                                contentColor = if (option == mode) Color.White else TextMuted,
                            ),
                            modifier = Modifier.height(48.dp),
                        ) { Text(option.label.uppercase(), fontSize = 9.sp, fontFamily = FontFamily.Monospace) }
                    }
                }
                Text(modeDescription(mode), color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = if (experimentalLocalBrain) Color(0xFF251610) else CasperPurple.copy(alpha = 0.08f)),
            border = BorderStroke(1.dp, if (experimentalLocalBrain) Color(0xFFFFB45C) else CasperPurple.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("BRAIN SAFETY // V0.9.2", color = if (experimentalLocalBrain) Color(0xFFFFB45C) else CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text(modelLabel, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(
                    if (experimentalLocalBrain) {
                        "Experimental LiteRT is enabled. It may crash the Android process at the native layer; CASPER will detect an interrupted inference and force Safe Brain on the next launch."
                    } else {
                        "Safe Brain is the default after the local LiteRT core repeatedly killed the app process. Your downloaded model is preserved on disk but is not loaded or invoked. Direct tools, memory, connections, notifications and assistant features stay available."
                    },
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("EXPERIMENTAL LOCAL BRAIN", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text(if (modelPath.isNullOrBlank()) "No local model installed." else "Model file preserved and available.", color = TextMuted, fontSize = 10.sp)
                    }
                    Switch(
                        checked = experimentalLocalBrain,
                        enabled = !modelPath.isNullOrBlank(),
                        onCheckedChange = { enabled ->
                            scope.launch {
                                runtime.preferences.setExperimentalLocalBrain(enabled)
                                message = if (enabled) {
                                    "Experimental local brain enabled. If native inference crashes, CASPER will recover into Safe Brain next launch."
                                } else {
                                    "Safe Brain enabled. Local model file was kept; only in-process inference was parked."
                                }
                            }
                        },
                    )
                }
                Text("Recommendation: leave this OFF on the current S24 build until the local model is moved into an isolated Android process.", color = TextMuted, fontSize = 10.sp, lineHeight = 15.sp)
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PanelBlack),
            border = BorderStroke(1.dp, PanelEdge),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("PROACTIVE INTELLIGENCE", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text("When Assistant or Autonomous is active, CASPER periodically checks important notifications, Gmail, calendar and Mission Control for meaningful changes.", color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf(30, 60, 120, 240).forEach { minutes ->
                        Button(onClick = {
                            scope.launch {
                                runtime.preferences.setAssistantPulseMinutes(minutes)
                                if (mode.proactive) AssistantScheduler.sync(context, true, minutes)
                            }
                        }, modifier = Modifier.height(44.dp)) {
                            Text(if (minutes < 60) "${minutes}M" else "${minutes / 60}H", fontSize = 9.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("URGENT ALERTS", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text("Surface high-value changes as notifications.", color = TextMuted, fontSize = 10.sp)
                    }
                    Switch(checked = urgentAlerts, onCheckedChange = { scope.launch { runtime.preferences.setUrgentAssistantAlerts(it) } })
                }
                Button(
                    onClick = { AssistantScheduler.runNow(context); message = "Assistant pulse queued." },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text("RUN PULSE NOW") }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = PanelBlack),
            border = BorderStroke(1.dp, PanelEdge),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("DAILY BRIEF", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("MORNING BRIEFING", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Weather · schedule · priority messages · missions · what to focus on.", color = TextMuted, fontSize = 10.sp)
                    }
                    Switch(checked = dailyEnabled, onCheckedChange = { scope.launch { runtime.preferences.setDailyBriefEnabled(it) } })
                }
                Text("TARGET TIME // ${hourLabel(dailyHour)}", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf(6, 7, 8, 9, 10).forEach { hour ->
                        Button(onClick = { scope.launch { runtime.preferences.setDailyBriefHour(hour) } }, modifier = Modifier.height(44.dp)) {
                            Text(if (hour == dailyHour) "✓ ${hourLabel(hour)}" else hourLabel(hour), fontSize = 9.sp)
                        }
                    }
                }
                Button(
                    onClick = {
                        scope.launch {
                            message = "Building daily brief…"
                            val result = runtime.runDailyBrief(background = false)
                            message = if (result.created) result.body else result.reason
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text("BUILD DAILY BRIEF NOW") }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = CasperPurple.copy(alpha = 0.08f)),
            border = BorderStroke(1.dp, CasperPurple.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("HANDLE IT // V0.9", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Text("Try: “Casper, handle this.”", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text("CASPER injects the live accessibility screen map into context. Safe Brain can expose and execute explicit accessibility controls; model-driven interpretation resumes only when a stable reasoning backend is active.", color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }

        if (message.isNotBlank()) Text(message, color = CasperCyan, fontSize = 11.sp, lineHeight = 16.sp)
        Spacer(Modifier.height(18.dp))
    }
}

private fun modeDescription(mode: AssistantModeLevel): String = when (mode) {
    AssistantModeLevel.OFF -> "Reason/read only. CASPER will not execute device or external write actions."
    AssistantModeLevel.ASK_ONLY -> "CASPER acts when you ask. Writes still stop for confirmation. No proactive background intelligence."
    AssistantModeLevel.ASSISTANT -> "CASPER proactively surfaces useful information and builds action chains, but external writes still stop for confirmation."
    AssistantModeLevel.AUTONOMOUS -> "CASPER can continue ordinary safe write steps without micro-asking. Sensitive/destructive actions still require confirmation; financial writes remain blocked."
}

private fun hourLabel(hour: Int): String = when {
    hour == 0 -> "12AM"
    hour < 12 -> "${hour}AM"
    hour == 12 -> "12PM"
    else -> "${hour - 12}PM"
}
