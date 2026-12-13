package com.casper.ai.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.casper.ai.connections.ConnectionConfigStore
import com.casper.ai.connections.GitHubDeviceAuthManager
import com.casper.ai.connections.OAuthBrokerManager
import com.casper.ai.core.CasperRuntime
import com.casper.ai.google.GoogleAuthorizationManager
import com.casper.ai.google.GoogleSessionStore
import com.casper.ai.security.SecretStore
import com.casper.ai.workgraph.GitHubClient
import com.casper.ai.workgraph.MondayClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ChatGPT-style account linking surface. Normal users see provider rows and CONNECT buttons.
 * Developer registrations and legacy API tokens live under Advanced instead of dominating the
 * main settings screen.
 */
@Composable
fun ConnectionsPage(runtime: CasperRuntime) {
    val context = LocalContext.current
    val activity = context.findActivityForConnections()
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val secrets = remember { SecretStore(context.applicationContext) }
    val config = remember { ConnectionConfigStore(context.applicationContext) }
    val githubClient = remember { GitHubClient(secrets) }
    val mondayClient = remember { MondayClient(secrets) }
    val githubAuth = remember { GitHubDeviceAuthManager(secrets) }
    val broker = remember { OAuthBrokerManager(context.applicationContext, config, secrets) }
    val googleStore = remember { GoogleSessionStore(context.applicationContext) }
    val googleManager = remember { GoogleAuthorizationManager(googleStore) }

    var refreshNonce by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var advanced by remember { mutableStateOf(false) }
    var banner by remember { mutableStateOf("") }
    var busyProvider by remember { mutableStateOf<String?>(null) }

    var googleSession by remember(refreshNonce) { mutableStateOf(googleStore.session()) }
    var googleFull by remember(refreshNonce) { mutableStateOf(googleStore.hasFullCapability()) }
    var githubStatus by remember { mutableStateOf(if (githubClient.isConfigured()) "Connected" else "Not connected") }
    var mondayStatus by remember { mutableStateOf(if (mondayClient.isConfigured()) "Connected" else "Not connected") }

    fun refresh() {
        googleSession = googleStore.session()
        googleFull = googleStore.hasFullCapability()
        refreshNonce++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshNonce++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(refreshNonce) {
        if (githubClient.isConfigured()) {
            githubStatus = withContext(Dispatchers.IO) { githubClient.status().getOrElse { "Connected · verification failed" } }
        }
        if (mondayClient.isConfigured()) {
            mondayStatus = withContext(Dispatchers.IO) { mondayClient.status().getOrElse { "Connected · verification failed" } }
        }
    }

    val googleResolutionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        busyProvider = null
        if (result.data == null) {
            banner = "Google authorization was cancelled or rejected. Verify the Android OAuth client package/SHA-1 and Google test-user access, then try again."
            return@rememberLauncherForActivityResult
        }
        val currentActivity = context.findActivityForConnections()
        if (currentActivity == null) {
            banner = "CASPER lost the foreground activity before Google authorization completed."
            return@rememberLauncherForActivityResult
        }
        googleManager.consumeResolution(currentActivity, result.data).fold(
            onSuccess = { connected ->
                refresh()
                banner = connected.accountEmail?.let { "Google connected as $it." } ?: "Google connected."
                runtime.memory.logActivity("connection_google", banner, "ok")
            },
            onFailure = { error ->
                banner = error.message ?: "Google authorization failed."
                runtime.memory.logActivity("connection_google", banner, "error")
            },
        )
    }

    fun connectGoogle() {
        val currentActivity = activity ?: run {
            banner = "Google authorization needs CASPER in the foreground."
            return
        }
        busyProvider = "google"
        banner = "Opening Google authorization…"
        googleManager.authorize(
            activity = currentActivity,
            onResolution = { pending ->
                googleResolutionLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            },
            onConnected = { connected ->
                busyProvider = null
                refresh()
                banner = connected.accountEmail?.let { "Google connected as $it." } ?: "Google connected."
                runtime.memory.logActivity("connection_google", banner, "ok")
            },
            onError = { error ->
                busyProvider = null
                banner = error
                runtime.memory.logActivity("connection_google", error, "error")
            },
        )
    }

    fun connectGitHub() {
        val clientId = config.githubClientId
        if (clientId.isBlank()) {
            advanced = true
            banner = "One-time GitHub OAuth app provisioning is needed. Add its public Client ID under Advanced Connections; after that, Connect is browser sign-in only."
            return
        }
        busyProvider = "github"
        banner = "Starting GitHub authorization…"
        scope.launch {
            val sessionResult = withContext(Dispatchers.IO) { githubAuth.begin(clientId) }
            val session = sessionResult.getOrElse { error ->
                busyProvider = null
                banner = error.message ?: "Could not start GitHub authorization."
                runtime.memory.logActivity("connection_github", banner, "error")
                return@launch
            }
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("CASPER GitHub code", session.userCode))
            banner = "GitHub code ${session.userCode} copied. Approve CASPER in the browser; I'll finish the connection automatically."
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(session.verificationUri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val result = withContext(Dispatchers.IO) {
                githubAuth.finish(clientId, session) { status ->
                    scope.launch { banner = status }
                }
            }
            busyProvider = null
            result.fold(
                onSuccess = {
                    githubStatus = withContext(Dispatchers.IO) { githubClient.status().getOrElse { "GitHub connected" } }
                    banner = githubStatus
                    refreshNonce++
                    runtime.memory.logActivity("connection_github", githubStatus, "ok")
                },
                onFailure = { error ->
                    banner = error.message ?: "GitHub authorization failed."
                    runtime.memory.logActivity("connection_github", banner, "error")
                },
            )
        }
    }

    fun connectViaBroker(provider: String) {
        broker.begin(provider).fold(
            onSuccess = { uri ->
                busyProvider = provider
                banner = "Opening ${provider.providerName()} authorization…"
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            onFailure = {
                busyProvider = null
                advanced = true
                banner = "${provider.providerName()} uses CASPER's secure OAuth relay so no client secret lives in the APK. Provision the relay once under Advanced Connections; the normal experience then becomes Connect → sign in → authorize."
            },
        )
    }

    val providerQuery = query.trim().lowercase()
    fun visible(vararg terms: String): Boolean = providerQuery.isBlank() || terms.any { it.lowercase().contains(providerQuery) }

    val connectedCount = listOf(
        googleSession != null,
        githubClient.isConfigured(),
        mondayClient.isConfigured(),
        secrets.has(SecretStore.MICROSOFT_ACCESS_TOKEN),
        secrets.has(SecretStore.SPOTIFY_ACCESS_TOKEN),
    ).count { it }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text("CONNECTIONS", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Text("Connect accounts once. CASPER handles tokens and permissions behind the scenes.", color = TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(12.dp))

        ConnectionSummaryCard(connectedCount = connectedCount, relayReady = broker.isProvisioned())
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search CASPER connections" },
            singleLine = true,
            label = { Text("Search connections") },
            placeholder = { Text("Gmail, GitHub, Monday, Spotify…") },
        )
        if (banner.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = CasperPurple.copy(alpha = 0.10f)),
                border = BorderStroke(1.dp, CasperPurple.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(banner, color = TextPrimary, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(12.dp))
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("ESSENTIALS", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(7.dp))

        if (visible("google", "gmail", "mail", "calendar", "drive", "docs", "sheets", "contacts")) {
            ProviderConnectionCard(
                mark = "G",
                title = "Google",
                subtitle = "Gmail · Calendar · Drive · Docs · Sheets · Contacts",
                status = googleSession?.accountEmail ?: if (googleSession != null) "Google connected" else "Not connected",
                connected = googleSession != null,
                detail = if (googleSession != null && !googleFull) "Reconnect once to approve the newest CASPER scopes." else "Google's native Android authorization screen handles consent.",
                busy = busyProvider == "google",
                actionLabel = when {
                    googleSession == null -> "CONNECT"
                    !googleFull -> "UPGRADE"
                    else -> "REFRESH"
                },
                onAction = ::connectGoogle,
                onDisconnect = if (googleSession != null) ({
                    val currentActivity = activity
                    if (currentActivity == null) {
                        banner = "CASPER must be in the foreground to disconnect Google."
                    } else {
                        busyProvider = "google"
                        googleManager.disconnect(
                            activity = currentActivity,
                            onDone = {
                                busyProvider = null
                                refresh()
                                banner = "Google disconnected."
                                runtime.memory.logActivity("connection_google", "Google access revoked", "ok")
                            },
                            onError = { error -> busyProvider = null; banner = error },
                        )
                    }
                }) else null,
            )
            Spacer(Modifier.height(8.dp))
        }

        if (visible("github", "code", "issues", "ci", "repositories")) {
            ProviderConnectionCard(
                mark = "GH",
                title = "GitHub",
                subtitle = "Repositories · Issues · Pull requests · Actions context",
                status = githubStatus,
                connected = githubClient.isConfigured(),
                detail = if (config.githubClientId.isBlank()) "OAuth app not provisioned yet. Advanced fallback still supports fine-grained PATs." else "Tap Connect, approve CASPER on GitHub, and return. No PAT copying required.",
                busy = busyProvider == "github",
                actionLabel = "CONNECT",
                onAction = ::connectGitHub,
                onDisconnect = if (githubClient.isConfigured()) ({
                    githubAuth.disconnect(); githubStatus = "Not connected"; refreshNonce++; banner = "GitHub disconnected."
                    runtime.memory.logActivity("connection_github", "GitHub token removed", "ok")
                }) else null,
            )
            Spacer(Modifier.height(8.dp))
        }

        if (visible("monday", "crm", "operations", "apex")) {
            ProviderConnectionCard(
                mark = "M",
                title = "Monday.com",
                subtitle = "CRM · Boards · Items · Operations",
                status = mondayStatus,
                connected = mondayClient.isConfigured(),
                detail = "OAuth 2.1 is routed through CASPER's relay so provider secrets never ship inside the Android app.",
                busy = busyProvider == "monday",
                actionLabel = "CONNECT",
                onAction = { connectViaBroker("monday") },
                onDisconnect = if (mondayClient.isConfigured()) ({
                    broker.disconnect("monday"); mondayStatus = "Not connected"; refreshNonce++; banner = "Monday disconnected."
                }) else null,
            )
            Spacer(Modifier.height(14.dp))
        }

        Text("MORE SERVICES", color = CasperCyanDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.4.sp)
        Spacer(Modifier.height(7.dp))

        if (visible("microsoft", "teams", "outlook", "onedrive", "office")) {
            ProviderConnectionCard(
                mark = "MS",
                title = "Microsoft 365",
                subtitle = "Teams · Outlook · OneDrive · Microsoft Graph",
                status = if (secrets.has(SecretStore.MICROSOFT_ACCESS_TOKEN)) "Connected" else "Not connected",
                connected = secrets.has(SecretStore.MICROSOFT_ACCESS_TOKEN),
                detail = "Browser sign-in through CASPER OAuth Relay. Tool modules can be layered on without changing the connection UX.",
                busy = busyProvider == "microsoft",
                actionLabel = "CONNECT",
                onAction = { connectViaBroker("microsoft") },
                onDisconnect = if (secrets.has(SecretStore.MICROSOFT_ACCESS_TOKEN)) ({ broker.disconnect("microsoft"); refreshNonce++ }) else null,
            )
            Spacer(Modifier.height(8.dp))
        }

        if (visible("spotify", "music", "playback", "playlist")) {
            ProviderConnectionCard(
                mark = "S",
                title = "Spotify",
                subtitle = "Playback · Library · Playlists · Recommendations context",
                status = if (secrets.has(SecretStore.SPOTIFY_ACCESS_TOKEN)) "Connected" else "Not connected",
                connected = secrets.has(SecretStore.SPOTIFY_ACCESS_TOKEN),
                detail = "OAuth sign-in stays separate from CASPER's reasoning core and can be revoked any time.",
                busy = busyProvider == "spotify",
                actionLabel = "CONNECT",
                onAction = { connectViaBroker("spotify") },
                onDisconnect = if (secrets.has(SecretStore.SPOTIFY_ACCESS_TOKEN)) ({ broker.disconnect("spotify"); refreshNonce++ }) else null,
            )
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { advanced = !advanced },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = PanelBlack, contentColor = TextPrimary),
            border = BorderStroke(1.dp, PanelEdge),
            shape = RoundedCornerShape(9.dp),
        ) {
            Text(if (advanced) "HIDE ADVANCED CONNECTIONS" else "ADVANCED CONNECTIONS", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
        AnimatedVisibility(advanced) {
            Column {
                Spacer(Modifier.height(10.dp))
                AdvancedConnectionProvisioning(runtime, config, secrets) { refreshNonce++ }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun ConnectionSummaryCard(connectedCount: Int, relayReady: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, PanelEdge),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).background(CasperPurple.copy(alpha = 0.16f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Text(connectedCount.toString(), color = CasperPurple, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }
            Column(Modifier.weight(1f)) {
                Text("CONNECTED SERVICES", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text("$connectedCount linked · OAuth relay ${if (relayReady) "ready" else "not provisioned"}", color = TextMuted, fontSize = 11.sp)
            }
            StatusPill(if (relayReady) "OAUTH READY" else "LOCAL", relayReady)
        }
    }
}

@Composable
private fun ProviderConnectionCard(
    mark: String,
    title: String,
    subtitle: String,
    status: String,
    connected: Boolean,
    detail: String,
    busy: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    onDisconnect: (() -> Unit)?,
) {
    Card(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$title connection. ${if (connected) "Connected" else "Not connected"}. $status" },
        colors = CardDefaults.cardColors(containerColor = PanelBlack),
        border = BorderStroke(1.dp, if (connected) CasperPurple.copy(alpha = 0.55f) else PanelEdge),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(
                    Modifier.size(46.dp).background(if (connected) CasperPurple.copy(alpha = 0.18f) else Color(0xFF101A22), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(mark, color = if (connected) CasperPurple else TextMuted, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = if (mark.length > 1) 11.sp else 17.sp)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(subtitle, color = TextMuted, fontSize = 11.sp, lineHeight = 15.sp)
                }
                StatusPill(if (connected) "CONNECTED" else "OFFLINE", connected)
            }
            Text(status, color = if (connected) CasperCyan else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text(detail, color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy,
                    onClick = onAction,
                    modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (connected) Color(0xFF16212A) else CasperPurple),
                    shape = RoundedCornerShape(9.dp),
                ) {
                    Text(if (busy) "CONNECTING…" else if (connected && actionLabel == "CONNECT") "RECONNECT" else actionLabel)
                }
                if (onDisconnect != null) {
                    Button(
                        enabled = !busy,
                        onClick = onDisconnect,
                        modifier = Modifier.height(50.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = TextMuted),
                        border = BorderStroke(1.dp, PanelEdge),
                        shape = RoundedCornerShape(9.dp),
                    ) { Text("DISCONNECT") }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, active: Boolean) {
    Box(
        Modifier.background(
            if (active) CasperCyan.copy(alpha = 0.10f) else Color(0xFF101A22),
            RoundedCornerShape(20.dp),
        ).padding(horizontal = 9.dp, vertical = 6.dp),
    ) {
        Text(label, color = if (active) CasperCyan else TextMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp)
    }
}

@Composable
private fun AdvancedConnectionProvisioning(
    runtime: CasperRuntime,
    config: ConnectionConfigStore,
    secrets: SecretStore,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val github = remember { GitHubClient(secrets) }
    val monday = remember { MondayClient(secrets) }
    var githubClientId by remember { mutableStateOf(config.githubClientId) }
    var relayUrl by remember { mutableStateOf(config.oauthBrokerBaseUrl) }
    var githubToken by remember { mutableStateOf("") }
    var mondayToken by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF080E14)),
        border = BorderStroke(1.dp, CasperPurple.copy(alpha = 0.38f)),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("ADVANCED CONNECTIONS", color = CasperPurple, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            Text("Normal use should not require this screen. It exists for one-time provider app provisioning and legacy token fallback.", color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)

            Text("GITHUB OAUTH", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            OutlinedTextField(
                value = githubClientId,
                onValueChange = { githubClientId = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("GitHub OAuth Client ID") },
                supportingText = { Text("Public identifier, not a secret. Enable Device Flow in the CASPER GitHub OAuth app.") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    config.githubClientId = githubClientId
                    status = "GitHub OAuth Client ID saved."
                    onChanged()
                }) { Text("SAVE") }
                Button(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/developers")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("GITHUB APPS") }
            }

            Text("CASPER OAUTH RELAY", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            OutlinedTextField(
                value = relayUrl,
                onValueChange = { relayUrl = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Relay base URL") },
                placeholder = { Text("https://connect.example.com") },
                supportingText = { Text("Used for providers whose client secret must never be embedded in the APK.") },
            )
            Button(onClick = {
                if (relayUrl.isNotBlank() && !relayUrl.trim().startsWith("https://")) {
                    status = "OAuth relay must use HTTPS."
                } else {
                    config.oauthBrokerBaseUrl = relayUrl
                    status = if (relayUrl.isBlank()) "OAuth relay removed." else "OAuth relay saved."
                    onChanged()
                }
            }) { Text("SAVE RELAY") }

            Text("MANUAL TOKEN FALLBACK", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("Kept from earlier CASPER versions. You can still use narrowly scoped tokens if you prefer them over OAuth.", color = TextMuted, fontSize = 11.sp)
            OutlinedTextField(
                value = githubToken,
                onValueChange = { githubToken = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("GitHub fine-grained PAT") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Button(onClick = {
                val clean = githubToken.trim()
                if (clean.isBlank()) status = "Paste a GitHub token first." else {
                    github.saveToken(clean); githubToken = ""; status = "GitHub fallback token saved in Android Keystore."; onChanged()
                    runtime.memory.logActivity("connection_github_manual", "Fine-grained GitHub token saved", "ok")
                }
            }) { Text("SAVE GITHUB TOKEN") }

            OutlinedTextField(
                value = mondayToken,
                onValueChange = { mondayToken = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Monday personal API token") },
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val clean = mondayToken.trim()
                    if (clean.isBlank()) status = "Paste a Monday token first." else {
                        monday.saveToken(clean); mondayToken = ""; status = "Monday fallback token saved in Android Keystore."; onChanged()
                        runtime.memory.logActivity("connection_monday_manual", "Monday API token saved", "ok")
                    }
                }) { Text("SAVE MONDAY TOKEN") }
                Button(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://monday.com/developers/apps/manage")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("MONDAY DEV") }
            }

            if (status.isNotBlank()) Text(status, color = CasperCyan, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        }
    }
}

private fun String.providerName(): String = when (lowercase()) {
    "monday" -> "Monday.com"
    "microsoft" -> "Microsoft"
    "spotify" -> "Spotify"
    "github" -> "GitHub"
    else -> replaceFirstChar { it.uppercase() }
}

private tailrec fun Context.findActivityForConnections(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityForConnections()
    else -> null
}
