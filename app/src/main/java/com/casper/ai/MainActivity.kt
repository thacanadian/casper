package com.casper.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.casper.ai.connections.ConnectionConfigStore
import com.casper.ai.connections.OAuthBrokerManager
import com.casper.ai.connections.SpotifyPkceAuthManager
import com.casper.ai.mind.FactExtractor
import com.casper.ai.presence.CasperPresenceService
import com.casper.ai.security.SecretStore
import com.casper.ai.ui.CasperAppV09
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val runtime by lazy { (application as CasperApplication).runtime }
    private val openBriefingRequest = MutableStateFlow(false)
    private val openConnectionsRequest = MutableStateFlow(false)
    private val openMindRequest = MutableStateFlow(false)
    private var manualWakeRequested = false
    private var voicePreviewRequested = false

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val audioGranted = grants[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        if (audioGranted) maybeStartPresence()
        maybePreviewVoice()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeIntent(intent)

        val permissions = buildList {
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (permissions.isEmpty()) {
            maybeStartPresence()
            maybePreviewVoice()
        } else permissionLauncher.launch(permissions.toTypedArray())

        setContent {
            com.casper.ai.ui.CasperTheme(runtime.preferences) {
            CasperAppV09(
                runtime = runtime,
                openBriefingRequest = openBriefingRequest,
                openConnectionsRequest = openConnectionsRequest,
                openMindRequest = openMindRequest,
            )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
        if (manualWakeRequested && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) maybeStartPresence()
        maybePreviewVoice()
    }

    private fun consumeIntent(intent: Intent?) {
        if (intent == null) return

        intent.data?.takeIf { it.isSpotifyCallback() }?.let { callback ->
            openConnectionsRequest.value = true
            lifecycleScope.launch { handleSpotifyCallback(callback) }
            intent.data = null
        }

        intent.data?.takeIf { it.isCasperConnectionCallback() }?.let { callback ->
            openConnectionsRequest.value = true
            lifecycleScope.launch { handleConnectionCallback(callback) }
            intent.data = null
        }

        if (intent.getBooleanExtra(EXTRA_OPEN_BRIEFING, false) || intent.action == ACTION_OPEN_BRIEFING) {
            openBriefingRequest.value = true
            intent.removeExtra(EXTRA_OPEN_BRIEFING)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_CONNECTIONS, false) || intent.action == ACTION_OPEN_CONNECTIONS) {
            openConnectionsRequest.value = true
            intent.removeExtra(EXTRA_OPEN_CONNECTIONS)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_MIND, false) || intent.action == ACTION_OPEN_MIND) {
            openMindRequest.value = true
            intent.removeExtra(EXTRA_OPEN_MIND)
        }
        if (intent.getBooleanExtra(EXTRA_MANUAL_WAKE, false) || intent.action == ACTION_MANUAL_WAKE) {
            manualWakeRequested = true
            intent.removeExtra(EXTRA_MANUAL_WAKE)
        }
        if (intent.action == ACTION_PREVIEW_VOICE) voicePreviewRequested = true

        val shared = when (intent.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() }
        if (shared != null) {
            val clipped = shared.take(MAX_SHARED_TEXT_CHARS)
            if (FactExtractor.looksSensitive(clipped)) {
                runtime.memory.logActivity("android_share_privacy", "Blocked credential-like shared content from CASPER memory", "protected")
                Toast.makeText(this, "CASPER detected credential-like content and did not save it to memory.", Toast.LENGTH_LONG).show()
            } else {
                runtime.memory.addMemory(
                    content = "User just shared this with CASPER from Android: $clipped",
                    category = "temporary",
                    source = "android_share",
                    expiresAt = System.currentTimeMillis() + SHARED_MEMORY_TTL_MS,
                )
                runtime.memory.addInsight(
                    kind = "android_share",
                    title = "SHARED TO CASPER",
                    body = "Captured from Android. Ask CASPER to summarize, research, compare, save, or act on it. Preview: ${clipped.replace(Regex("\\s+"), " ").take(180)}",
                    priority = "normal",
                    fingerprint = "android-share-${clipped.hashCode()}-${System.currentTimeMillis() / 60_000L}",
                )
                runtime.memory.logActivity("android_share_in", "Captured ${clipped.length} characters into local CASPER memory", "ok")
                Toast.makeText(this, "Shared to CASPER — ask me what to do with it.", Toast.LENGTH_SHORT).show()
            }
            intent.removeExtra(Intent.EXTRA_TEXT)
            intent.removeExtra(Intent.EXTRA_PROCESS_TEXT)
        }
    }

    private suspend fun handleSpotifyCallback(uri: Uri) {
        val secrets = SecretStore(applicationContext)
        val config = ConnectionConfigStore(applicationContext)
        val spotify = SpotifyPkceAuthManager(applicationContext, config, secrets)
        val result = withContext(Dispatchers.IO) { spotify.handleCallback(uri) }
        result.fold(
            onSuccess = { account ->
                val message = "Spotify connected · ${account.label}."
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                runtime.memory.logActivity("connection_spotify", message, "ok")
            },
            onFailure = { error ->
                val message = error.message ?: "Spotify authorization failed."
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                runtime.memory.logActivity("connection_spotify", message, "error")
            },
        )
    }

    private suspend fun handleConnectionCallback(uri: Uri) {
        val secrets = SecretStore(applicationContext)
        val config = ConnectionConfigStore(applicationContext)
        val broker = OAuthBrokerManager(applicationContext, config, secrets)
        val result = withContext(Dispatchers.IO) { broker.handleCallback(uri) }
        result.fold(
            onSuccess = { connected ->
                val message = "${connected.provider.replaceFirstChar { it.uppercase() }} connected${connected.accountLabel.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}."
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                runtime.memory.logActivity("oauth_callback", message, "ok")
            },
            onFailure = { error ->
                val message = error.message ?: "Connection authorization failed."
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                runtime.memory.logActivity("oauth_callback", message, "error")
            },
        )
    }

    private fun maybeStartPresence() {
        lifecycleScope.launch {
            if (manualWakeRequested) {
                manualWakeRequested = false
                ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, CasperPresenceService::class.java).setAction(CasperPresenceService.ACTION_MANUAL_WAKE))
            } else if (runtime.preferences.isWakeWordEnabled()) {
                ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, CasperPresenceService::class.java).setAction(CasperPresenceService.ACTION_START))
            }
        }
    }

    private fun maybePreviewVoice() {
        if (!voicePreviewRequested) return
        voicePreviewRequested = false
        runtime.voice.previewVoice()
        runtime.memory.logActivity("voice_preview", "Played CASPER v0.9 voice preview", "ok")
    }

    private fun Uri.isSpotifyCallback(): Boolean =
        scheme.equals(SpotifyPkceAuthManager.REDIRECT_SCHEME, ignoreCase = true) && host.equals(SpotifyPkceAuthManager.REDIRECT_HOST, ignoreCase = true)

    private fun Uri.isCasperConnectionCallback(): Boolean =
        scheme.equals("casper", ignoreCase = true) && host.equals("connect", ignoreCase = true) && path == "/complete"

    companion object {
        const val EXTRA_OPEN_BRIEFING = "com.casper.ai.extra.OPEN_BRIEFING"
        const val EXTRA_OPEN_CONNECTIONS = "com.casper.ai.extra.OPEN_CONNECTIONS"
        const val EXTRA_OPEN_MIND = "com.casper.ai.extra.OPEN_MIND"
        const val EXTRA_MANUAL_WAKE = "com.casper.ai.extra.MANUAL_WAKE"
        const val ACTION_MANUAL_WAKE = "com.casper.ai.action.MANUAL_WAKE_ACTIVITY"
        const val ACTION_OPEN_BRIEFING = "com.casper.ai.action.OPEN_BRIEFING_ACTIVITY"
        const val ACTION_OPEN_CONNECTIONS = "com.casper.ai.action.OPEN_CONNECTIONS_ACTIVITY"
        const val ACTION_OPEN_MIND = "com.casper.ai.action.OPEN_MIND_ACTIVITY"
        const val ACTION_PREVIEW_VOICE = "com.casper.ai.action.PREVIEW_VOICE_ACTIVITY"
        private const val MAX_SHARED_TEXT_CHARS = 24_000
        private const val SHARED_MEMORY_TTL_MS = 14L * 24L * 60L * 60L * 1000L
    }
}
