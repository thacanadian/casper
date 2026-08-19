package com.casper.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.casper.ai.core.CasperRuntime
import com.casper.ai.memory.conversationHealth
import com.casper.ai.memory.recentConversationRows
import com.casper.ai.mind.FactExtractor
import com.casper.ai.mind.privateFactMetadata
import java.text.DateFormat
import java.util.Date

private enum class MindSection(val label: String) {
    NOW("NOW"), FACTS("FACTS"), PEOPLE("PEOPLE + PROJECTS"), HISTORY("HISTORY"),
}

@Composable
fun MindCenterPage(runtime: CasperRuntime) {
    var section by remember { mutableStateOf(MindSection.NOW) }
    var refresh by remember { mutableStateOf(0) }
    var search by remember { mutableStateOf("") }
    val health = remember(refresh) { runtime.mind.health() }
    val conversation = remember(refresh) { runtime.memory.conversationHealth() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("CASPER MIND", color = TextPrimary, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 18.sp)
        Text(
            "Current truth, people, projects and conversational continuity. CASPER keeps old values for history, but only the newest current fact is injected into reasoning.",
            color = TextMuted,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MindMetric("FACTS", health.currentFacts.toString(), Modifier.weight(1f))
            MindMetric("ENTITIES", health.entities.toString(), Modifier.weight(1f))
            MindMetric("FIXES", health.corrections.toString(), Modifier.weight(1f))
            MindMetric("PRIVATE", health.privateFacts.toString(), Modifier.weight(1f))
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search CASPER Mind" },
            singleLine = true,
            label = { Text("Search Mind") },
            placeholder = { Text("person, project, preference, location…") },
        )

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MindSection.entries.forEach { item ->
                Button(onClick = { section = item }) { Text(item.label) }
            }
            Button(onClick = { refresh++ }) { Text("REFRESH") }
        }

        when (section) {
            MindSection.NOW -> MindNow(runtime, refresh, health.currentFacts, health.privateFacts, conversation.messagesLast24h, search)
            MindSection.FACTS -> MindFacts(runtime, search, refresh) { refresh++ }
            MindSection.PEOPLE -> MindEntities(runtime, search, refresh)
            MindSection.HISTORY -> MindHistory(runtime, search, refresh)
        }

        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun MindNow(
    runtime: CasperRuntime,
    generation: Int,
    factCount: Int,
    privateCount: Int,
    recentMessages: Int,
    search: String,
) {
    val facts = remember(search, generation) { runtime.mind.search(search, 12, includeSensitive = false) }
    val missions = remember(generation) { runtime.memory.listMissions("active", 8) }
    val recent = remember(recentMessages, generation) { runtime.memory.recentConversationRows(6, 8) }

    MindCard {
        Text("MIND STATUS // ONLINE", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Text("$factCount current facts · $privateCount encrypted private facts · $recentMessages messages in the last 24h", color = TextPrimary, fontSize = 12.sp)
        Text(
            "Automatic learning is intentionally conservative. CASPER only promotes high-confidence personal statements into structured facts; ordinary chat still uses the filtered 14-day memory system.",
            color = TextMuted,
            fontSize = 11.sp,
        )
    }

    if (facts.isNotEmpty()) {
        Text("CURRENT TRUTH", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
        facts.forEach { fact ->
            MindCard {
                Text(fact.predicate.replace('_', ' ').uppercase(), color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Text(fact.value, color = TextPrimary, fontSize = 13.sp)
                Text("${fact.source.uppercase()} · ${"%.0f".format(fact.confidence * 100)}% confidence", color = TextMuted, fontSize = 9.sp)
            }
        }
    }

    if (missions.isNotEmpty()) {
        Text("ACTIVE OBJECTIVES", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
        missions.forEach { mission ->
            MindCard {
                Text("P${mission.priority} // ${mission.title}", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Text(mission.objective, color = TextPrimary, fontSize = 12.sp)
            }
        }
    }

    if (recent.isNotEmpty()) {
        Text("CONVERSATION CONTINUITY", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
        recent.take(6).forEach { row ->
            MindCard {
                Text(if (row.role == "assistant") "CASPER" else "YOU", color = if (row.role == "assistant") CasperPurple else CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Text(row.content.take(700), color = TextPrimary, fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun MindFacts(runtime: CasperRuntime, search: String, generation: Int, onChanged: () -> Unit) {
    var subject by remember { mutableStateOf("user") }
    var predicate by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var privateFact by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var localRefresh by remember { mutableStateOf(0) }
    val facts = remember(search, localRefresh, generation) { runtime.mind.search(search, 80, includeSensitive = false) }
    val privateRows = remember(localRefresh, generation) { runtime.mind.privateFactMetadata(60) }

    MindCard {
        Text("ADD / CORRECT A FACT", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Text(
            "Saving the same subject + field with a new value supersedes the old value instead of deleting history.",
            color = TextMuted,
            fontSize = 11.sp,
        )
        OutlinedTextField(subject, { subject = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Subject") })
        OutlinedTextField(predicate, { predicate = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Field / predicate") }, placeholder = { Text("favorite_music, employer, car…") })
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text("Current value") }, minLines = 2)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PRIVATE FACT", color = TextPrimary, fontSize = 11.sp)
                Text("Encrypt personal context at rest and exclude it from automatic model context. Credentials still belong in the Connections secret vault, not Mind.", color = TextMuted, fontSize = 10.sp)
            }
            Switch(checked = privateFact, onCheckedChange = { privateFact = it })
        }
        Button(
            enabled = predicate.isNotBlank() && value.isNotBlank(),
            onClick = {
                if (FactExtractor.looksSensitive(value) || FactExtractor.looksSensitive(predicate)) {
                    status = "That looks like a credential or financial secret. Use Connections / Advanced instead; CASPER Mind will not store it."
                    runtime.memory.logActivity("mind_secret_rejected", "Rejected credential-like Mind fact", "protected")
                } else {
                    val result = runtime.mind.upsertFact(subject, predicate, value, 1.0, "explicit", privateFact, "User corrected fact from Mind Center")
                    status = if (result.corrected) "Updated current truth and kept the previous value in History." else "Saved as current truth."
                    runtime.memory.logActivity("mind_fact", "$subject.$predicate updated from Mind Center", "ok")
                    predicate = ""
                    value = ""
                    privateFact = false
                    localRefresh++
                    onChanged()
                }
            },
        ) { Text("SAVE CURRENT FACT") }
        if (status.isNotBlank()) Text(status, color = if (status.startsWith("That looks")) SignalPink else CasperCyanDim, fontSize = 10.sp)
    }

    Text("CURRENT FACTS", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
    if (facts.isEmpty()) {
        MindCard { Text("No current non-private facts match this search.", color = TextMuted, fontSize = 11.sp) }
    } else {
        facts.forEach { fact ->
            MindCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${fact.subject}.${fact.predicate}", color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                    Text(fact.source.uppercase(), color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
                }
                Text(fact.value, color = TextPrimary, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${"%.0f".format(fact.confidence * 100)}% confidence", color = TextMuted, fontSize = 9.sp)
                    Text("UPDATED ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(fact.updatedAt))}", color = TextMuted, fontSize = 9.sp)
                }
                Text(
                    "FORGET THIS FACT",
                    color = SignalPink,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    modifier = Modifier
                        .clickable {
                            runtime.mind.forgetFact(fact.id)
                            runtime.memory.logActivity("mind_forget", "Forgot ${fact.subject}.${fact.predicate}", "ok")
                            localRefresh++
                            onChanged()
                        }
                        .padding(vertical = 8.dp)
                        .semantics { contentDescription = "Forget ${fact.predicate} fact" },
                )
            }
        }
    }

    if (privateRows.isNotEmpty()) {
        Text("ENCRYPTED PRIVATE FACTS", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
        MindCard {
            Text("Values stay redacted here by design. They are encrypted at rest and are not injected into normal model context.", color = TextMuted, fontSize = 10.sp)
        }
        privateRows.forEach { fact ->
            MindCard {
                Text("${fact.subject}.${fact.predicate}", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Text("•••••••• // ENCRYPTED", color = TextPrimary, fontSize = 12.sp)
                Text("UPDATED ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(fact.updatedAt))}", color = TextMuted, fontSize = 9.sp)
                Text(
                    "FORGET PRIVATE FACT",
                    color = SignalPink,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    modifier = Modifier
                        .clickable {
                            runtime.mind.forgetFact(fact.id)
                            runtime.memory.logActivity("mind_forget_private", "Forgot encrypted ${fact.subject}.${fact.predicate}", "ok")
                            localRefresh++
                            onChanged()
                        }
                        .padding(vertical = 8.dp)
                        .semantics { contentDescription = "Forget private ${fact.predicate} fact" },
                )
            }
        }
    }
}

@Composable
private fun MindEntities(runtime: CasperRuntime, search: String, generation: Int) {
    val entities = remember(search, generation) { runtime.mind.entities(search, 80) }
    Text("PEOPLE + PROJECTS + PLACES + DEVICES", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
    if (entities.isEmpty()) {
        MindCard {
            Text("No matching entities yet.", color = TextPrimary)
            Text("CASPER automatically creates entities for high-confidence facts such as employer, location, phone, vehicle and active projects.", color = TextMuted, fontSize = 11.sp)
        }
    } else {
        entities.forEach { entity ->
            MindCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(entity.type.uppercase(), color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                    Text("P${entity.importance}", color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
                }
                Text(entity.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                entity.summary?.takeIf(String::isNotBlank)?.let { Text(it, color = TextMuted, fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun MindHistory(runtime: CasperRuntime, search: String, generation: Int) {
    val corrections = remember(generation) { runtime.mind.recentCorrections(50) }
    val conversationRows = remember(search, generation) {
        runtime.memory.recentConversationRows(72, 60).filter { search.isBlank() || it.content.contains(search, ignoreCase = true) }
    }

    Text("CORRECTION LEDGER", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
    if (corrections.isEmpty()) {
        MindCard { Text("No fact corrections yet. When a current fact changes, CASPER keeps the old value here instead of pretending it never existed.", color = TextMuted, fontSize = 11.sp) }
    } else {
        corrections.forEach { correction ->
            MindCard {
                Text(correction.predicate.replace('_', ' ').uppercase(), color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                Text("OLD // ${correction.oldValue}", color = TextMuted, fontSize = 11.sp)
                Text("CURRENT // ${correction.newValue}", color = TextPrimary, fontSize = 12.sp)
                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(correction.createdAt)), color = TextMuted, fontSize = 9.sp)
            }
        }
    }

    Text("RECENT CONVERSATION", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
    conversationRows.take(30).forEach { row ->
        MindCard {
            Text(if (row.role == "assistant") "CASPER" else "YOU", color = if (row.role == "assistant") CasperPurple else CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
            Text(row.content.take(1200), color = TextPrimary, fontSize = 11.sp, lineHeight = 15.sp)
            Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(row.createdAt)), color = TextMuted, fontSize = 9.sp)
        }
    }
}

@Composable
private fun MindMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(9.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = CasperPurple, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(label, color = TextMuted, fontFamily = FontFamily.Monospace, fontSize = 7.sp)
        }
    }
}

@Composable
private fun MindCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(9.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}
