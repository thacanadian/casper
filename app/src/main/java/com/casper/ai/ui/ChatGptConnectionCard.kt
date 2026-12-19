package com.casper.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.casper.ai.core.CasperRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun ChatGptConnectionCard(runtime: CasperRuntime) {
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(runtime.chatGptAuth.connected()) }
    var account by remember { mutableStateOf(runtime.chatGptAuth.account()) }
    var consent by remember { mutableStateOf(runtime.providerConfig.selected == "chatgpt" && !runtime.providerConfig.localOnly) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val activeLabel by runtime.modelLabel.collectAsState()
    fun connect() {
        busy = true
        status = if (connected) "Checking your ChatGPT connection…" else "Finish signing in in your browser, then return here."
        scope.launch {
            val config = runtime.providerConfig
            val previousProvider = config.selected
            val previousLocalOnly = config.localOnly
            var switched = false
            try {
                if (!runtime.chatGptAuth.connected()) runtime.chatGptAuth.signIn()
                val models = runtime.chatGptAuth.models()
                check(models.isNotEmpty()) { "Your account returned no available ChatGPT models. Check plan access and try again." }
                config.selected = "chatgpt"
                if (config.model !in models) config.model = models.first()
                config.localOnly = false
                switched = true
                runtime.cancelPendingAction()
                status = "Testing CASPER → ChatGPT…"
                val answer = runtime.networkBrain.respond("", "Reply with exactly: CASPER connected.", "")
                status = "ChatGPT replied: $answer\nDirect ChatGPT chat is active. Tap BACK to talk to CASPER."
                switched = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "Could not activate ChatGPT: ${e.message ?: "Connection failed."} Your previous chat mode is unchanged."
            } finally {
                if (switched) { config.selected = previousProvider; config.localOnly = previousLocalOnly }
                connected = runtime.chatGptAuth.connected()
                account = runtime.chatGptAuth.account()
                runtime.refreshProviderStatus()
                busy = false
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("CHATGPT", color = CasperPurple, style = MaterialTheme.typography.titleLarge)
            Text("CASPER → ChatGPT", style = MaterialTheme.typography.titleMedium)
            Text("Sign in with your ChatGPT account. No Ollama server, computer, or API key is needed.")
            Text("Current mode: $activeLabel")
            if (connected) Text("Signed in: $account")
            Text("Uses your ChatGPT plan allowance and requires account eligibility. Keep credit spending off in ChatGPT usage settings if you want to avoid extra charges.")
            Row {
                Checkbox(checked = consent, enabled = !busy, onCheckedChange = {
                    consent = it
                    if (!it && runtime.providerConfig.selected == "chatgpt") {
                        runtime.providerConfig.localOnly = true
                        runtime.cancelPendingAction()
                        runtime.refreshProviderStatus()
                        status = "ChatGPT messages are paused."
                    }
                })
                Text("Allow messages I send and recent chat turns to go directly to ChatGPT.", Modifier.padding(top = 8.dp).weight(1f))
            }
            Text("Saved memory, notifications, screen contents and background briefings stay on this phone. Phone commands still use CASPER's confirmation rules.")
            Button(onClick = ::connect, enabled = consent && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (connected) "Use ChatGPT and test connection" else "Continue with ChatGPT")
            }
            if (connected) {
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    runtime.providerConfig.localOnly = true
                    runtime.cancelPendingAction()
                    runtime.refreshProviderStatus()
                    consent = false
                    status = "Local-only mode enabled. ChatGPT messages are paused."
                }) { Text("Pause ChatGPT · keep messages local") }
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    runtime.providerConfig.localOnly = true
                    runtime.cancelPendingAction()
                    runtime.refreshProviderStatus()
                    scope.launch {
                        try { status = runtime.chatGptAuth.signOut() }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { status = e.message ?: "Sign-out failed." }
                        finally {
                            connected = runtime.chatGptAuth.connected()
                            account = runtime.chatGptAuth.account()
                            consent = false
                            runtime.refreshProviderStatus()
                            busy = false
                        }
                    }
                }) { Text("Sign out of ChatGPT") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (status.isNotBlank()) Text(status)
        }
    }
}
