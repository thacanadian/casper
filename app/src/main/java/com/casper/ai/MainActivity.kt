package com.casper.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.casper.ai.presence.CasperPresenceService
import com.casper.ai.ui.CasperApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val runtime by lazy { (application as CasperApplication).runtime }
    private val openBriefingRequest = MutableStateFlow(false)
    private var manualWakeRequested = false
    private var voicePreviewRequested = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioGranted = grants[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        if (audioGranted) maybeStartPresence()
        maybePreviewVoice()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeIntent(intent)

        val permissions = buildList {
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (permissions.isEmpty()) {
            maybeStartPresence()
            maybePreviewVoice()
        } else {
            permissionLauncher.launch(permissions.toTypedArray())
        }

        setContent {
            CasperApp(runtime = runtime, openBriefingRequest = openBriefingRequest)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
        if (manualWakeRequested && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            maybeStartPresence()
        }
        maybePreviewVoice()
    }

    private fun consumeIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_BRIEFING, false) || intent.action == ACTION_OPEN_BRIEFING) {
            openBriefingRequest.value = true
            intent.removeExtra(EXTRA_OPEN_BRIEFING)
        }
        if (intent.getBooleanExtra(EXTRA_MANUAL_WAKE, false) || intent.action == ACTION_MANUAL_WAKE) {
            manualWakeRequested = true
            intent.removeExtra(EXTRA_MANUAL_WAKE)
        }
        if (intent.action == ACTION_PREVIEW_VOICE) {
            voicePreviewRequested = true
        }
        val shared = when (intent.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() }
        if (shared != null) {
            val clipped = shared.take(MAX_SHARED_TEXT_CHARS)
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
            intent.removeExtra(Intent.EXTRA_TEXT)
            intent.removeExtra(Intent.EXTRA_PROCESS_TEXT)
        }
    }

    private fun maybeStartPresence() {
        lifecycleScope.launch {
            if (manualWakeRequested) {
                manualWakeRequested = false
                ContextCompat.startForegroundService(
                    this@MainActivity,
                    Intent(this@MainActivity, CasperPresenceService::class.java)
                        .setAction(CasperPresenceService.ACTION_MANUAL_WAKE),
                )
            } else if (runtime.preferences.isWakeWordEnabled()) {
                ContextCompat.startForegroundService(
                    this@MainActivity,
                    Intent(this@MainActivity, CasperPresenceService::class.java)
                        .setAction(CasperPresenceService.ACTION_START),
                )
            }
        }
    }

    private fun maybePreviewVoice() {
        if (!voicePreviewRequested) return
        voicePreviewRequested = false
        runtime.voice.previewVoice()
        runtime.memory.logActivity("voice_preview", "Played CASPER Commander voice preview", "ok")
    }

    companion object {
        const val EXTRA_OPEN_BRIEFING = "com.casper.ai.extra.OPEN_BRIEFING"
        const val EXTRA_MANUAL_WAKE = "com.casper.ai.extra.MANUAL_WAKE"
        const val ACTION_MANUAL_WAKE = "com.casper.ai.action.MANUAL_WAKE_ACTIVITY"
        const val ACTION_OPEN_BRIEFING = "com.casper.ai.action.OPEN_BRIEFING_ACTIVITY"
        const val ACTION_PREVIEW_VOICE = "com.casper.ai.action.PREVIEW_VOICE_ACTIVITY"
        private const val MAX_SHARED_TEXT_CHARS = 24_000
        private const val SHARED_MEMORY_TTL_MS = 14L * 24L * 60L * 60L * 1000L
    }
}
