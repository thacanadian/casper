package com.casper.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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
    private val sharedTextRequest = MutableStateFlow<String?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioGranted = grants[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
        if (audioGranted) maybeStartPresence()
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
        if (permissions.isEmpty()) maybeStartPresence() else permissionLauncher.launch(permissions.toTypedArray())

        setContent {
            CasperApp(
                runtime = runtime,
                openBriefingRequest = openBriefingRequest,
                sharedTextRequest = sharedTextRequest,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_BRIEFING, false)) {
            openBriefingRequest.value = true
            intent.removeExtra(EXTRA_OPEN_BRIEFING)
        }
        val shared = when (intent.action) {
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() }
        if (shared != null) {
            sharedTextRequest.value = shared.take(MAX_SHARED_TEXT_CHARS)
            runtime.memory.logActivity("android_share_in", "Received ${shared.length.coerceAtMost(MAX_SHARED_TEXT_CHARS)} characters into CASPER", "ok")
            intent.removeExtra(Intent.EXTRA_TEXT)
            intent.removeExtra(Intent.EXTRA_PROCESS_TEXT)
        }
    }

    private fun maybeStartPresence() {
        lifecycleScope.launch {
            if (runtime.preferences.isWakeWordEnabled()) {
                ContextCompat.startForegroundService(
                    this@MainActivity,
                    Intent(this@MainActivity, CasperPresenceService::class.java)
                        .setAction(CasperPresenceService.ACTION_START),
                )
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_BRIEFING = "com.casper.ai.extra.OPEN_BRIEFING"
        private const val MAX_SHARED_TEXT_CHARS = 24_000
    }
}
