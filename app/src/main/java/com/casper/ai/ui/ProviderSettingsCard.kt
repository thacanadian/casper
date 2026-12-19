package com.casper.ai.ui

import androidx.compose.foundation.text.selection.SelectionContainer
import com.casper.ai.providers.cloudOrigin
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.casper.ai.core.CasperRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun ProviderSettingsCard(runtime: CasperRuntime) {
    val context = LocalContext.current
    val config = runtime.providerConfig
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(config.selected) }
    var localOnly by remember { mutableStateOf(config.localOnly) }
    var endpoint by remember(selected) { mutableStateOf(config.endpoint) }
    var model by remember(selected) { mutableStateOf(config.model) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(runtime.chatGptAuth.account()) }
    var models by remember { mutableStateOf(emptyList<String>()) }
    fun run(block: suspend () -> String) {
        busy = true
        scope.launch {
            try { status = block(); account = runtime.chatGptAuth.account() }
            catch(e: CancellationException) { throw e }
            catch(e: Exception) { status = e.message ?: "Connection failed." }
            finally { busy = false }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("CASPER BRAIN", color = CasperPurple)
            Text("Choose a provider. Existing memory stays on this phone. No paid API fallback.")
            for ((id,label) in listOf("local" to "On-device", "chatgpt" to "ChatGPT plan", "vercel" to "CASPER Cloud (Vercel)", "ollama" to "Ollama", "openclaw" to "OpenClaw")) {
                Row {
                    RadioButton(selected == id, onClick = { config.selected = id; selected = id; status = ""; runtime.cancelPendingAction(); runtime.refreshProviderStatus() }, enabled = !busy)
                    Text(label, modifier = Modifier.padding(top=12.dp))
                }
            }
            Row {
                Switch(localOnly, onCheckedChange = { localOnly = it; config.localOnly = it; runtime.cancelPendingAction(); runtime.refreshProviderStatus() }, enabled = !busy)
                Text("Local-only mode", Modifier.padding(12.dp))
            }
            Text(if(localOnly) "Network inference is blocked." else "The current message and recent messages sent in this session may leave this phone. Saved memory, screen contents and background briefings stay local. For private conversations, turn local-only mode on.")
            when(selected) {
                "chatgpt" -> {
                    Text(account)
                    Text("Uses your existing plan allowance. In ChatGPT usage settings, leave credit spending off to avoid extra cost.")
                    Button(enabled = !busy, onClick = { run { runtime.chatGptAuth.signIn(); models = runtime.chatGptAuth.models(); "Connected. Choose a model, disable local-only for non-sensitive messages, then test." } }) { Text("Continue with ChatGPT") }
                    if(runtime.chatGptAuth.connected()) {
                        Button(enabled = !busy, onClick = { run { models = runtime.chatGptAuth.models(); "Models refreshed." } }) { Text("Refresh models") }
                        for(item in models) TextButton(onClick = { model = item; config.model = item }) { Text(if(model == item) "✓ $item" else item) }
                        Button(enabled = !busy, onClick = { run { runtime.chatGptAuth.signOut() } }) { Text("Sign out") }
                    }
                    TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/settings/usage"))) }) { Text("Manage usage") }
                }
                "vercel" -> {
                    Text("Every message needs a separate chat approval. Start with “plan:” for an ordered checklist. Other messages require your private Ollama server.")
                    OutlinedTextField(endpoint, { endpoint = it; status = "" }, label = { Text("Vercel production HTTPS origin") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(enabled = !busy, onClick = {
                        status = runCatching {
                            val origin = cloudOrigin(endpoint)
                            runtime.cancelPendingAction()
                            config.endpoint = origin
                            endpoint = origin
                            "Set CASPER_DEVICE_SHA256 in Vercel to this enrollment hash:\n" + runtime.vercelBrain.enrollmentDigest(origin)
                        }.getOrElse { it.message ?: "Invalid origin." }
                    }) { Text("Save and show enrollment hash") }
                    Button(enabled = !busy && !localOnly && endpoint.isNotBlank() && endpoint == config.endpoint, onClick = {
                        run { runtime.vercelBrain.status(endpoint) }
                    }) { Text("Check cloud status") }
                }
                "ollama" -> {
                    OutlinedTextField(endpoint, { endpoint = it }, label = { Text("Private HTTPS Ollama server URL") }, modifier = Modifier.fillMaxWidth(), singleLine=true)
                    OutlinedTextField(model, { model = it }, label = { Text("Installed model name") }, modifier = Modifier.fillMaxWidth(), singleLine=true)
                    Button(enabled = !busy, onClick = {
                        status = runCatching { config.endpoint = endpoint.trim(); config.model = model; "Saved." }.getOrElse { it.message ?: "Invalid configuration." }
                    }) { Text("Save server") }
                }
                "openclaw" -> Text("Blocked pending gateway verification. Its chat API can execute remote tools without CASPER's approval gates. Use Ollama directly until a dedicated tool-disabled, local-model agent is configured and tested.")
                else -> Text("Uses the existing local model when enabled and loaded, otherwise Safe Brain. Safe Brain handles local commands and memory but is not a full language model.")
            }
            if(selected in setOf("chatgpt", "ollama")) Button(enabled = !busy && !localOnly, onClick = {
                run { "Provider test completed: " + runtime.networkBrain.respond("", "Reply with exactly: CASPER connected.", "") }
            }) { Text("Test connection") }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank()) SelectionContainer { Text(status) }
        }
    }
}
