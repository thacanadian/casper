package com.casper.ai.presence

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.casper.ai.CasperApplication
import com.casper.ai.MainActivity
import com.casper.ai.R
import com.casper.ai.core.CasperStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class CasperPresenceService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val active = AtomicBoolean(false)

    private val runtime by lazy { (application as CasperApplication).runtime }
    private val models by lazy { WakeWordModelManager(this) }
    private val wakeEngine by lazy { SherpaWakeWordEngine(this, models) }
    private val overlay by lazy { FloatingCoreOverlay(this) }

    private var sessionTurns = 0
    private var sessionActive = false
    private var tapToInterrupt = true
    private var manualWakePending = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        scope.launch {
            runtime.preferences.tapToInterrupt.collect { tapToInterrupt = it }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                active.set(false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MANUAL_WAKE -> manualWakePending = true
        }

        active.set(true)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification("CASPER presence is starting…"),
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
        )

        if (sessionActive && manualWakePending) {
            manualWakePending = false
            runtime.voice.interruptSpeech()
            runtime.voice.cancelListening()
            overlay.update(CasperStatus.LISTENING, "Go ahead.")
            mainHandler.postDelayed({ listenForCommand(isFollowUp = true) }, 90L)
        } else {
            prepareAndListen()
        }
        return START_STICKY
    }

    private fun prepareAndListen() {
        scope.launch {
            if (!models.isInstalled()) {
                updateNotification("Downloading local wake-word model…")
                val result = models.ensureInstalled { progress ->
                    if (progress % 5 == 0) updateNotification("Installing wake core… $progress%")
                }
                if (result.isFailure) {
                    val message = result.exceptionOrNull()?.message ?: "unknown model error"
                    runtime.memory.logActivity("wake_model_error", message, "error")
                    updateNotification("Wake model failed. Open CASPER to retry.")
                    return@launch
                }
                runtime.memory.logActivity("wake_model", "CASPER wake model installed", "ok")
            }

            if (manualWakePending) {
                manualWakePending = false
                handleWake("quick_settings")
            } else {
                updateNotification("Listening locally for “Casper”")
                startWakeLoop()
            }
        }
    }

    private fun startWakeLoop() {
        if (!active.get() || sessionActive || wakeEngine.isRunning()) return
        val result = wakeEngine.start { keyword ->
            mainHandler.post { handleWake(keyword) }
        }
        result.exceptionOrNull()?.let {
            runtime.memory.logActivity("wake_error", it.message ?: "wake engine error", "error")
            updateNotification("Wake listener paused: ${it.message ?: "error"}")
        }
    }

    private fun handleWake(keyword: String) {
        if (!active.get()) return
        wakeEngine.stop()
        sessionActive = true
        sessionTurns = 0
        runtime.memory.logActivity("wake_word", keyword, "ok")
        runtime.setStatus(CasperStatus.LISTENING)
        overlay.show(CasperStatus.LISTENING, "Yeah? I'm listening.") { openCasper() }
        updateNotification("CASPER is awake")

        val acknowledgement = listOf("Yeah?", "What's up?", "I'm here.", "Yep?").random()
        runtime.voice.speak(acknowledgement) {
            mainHandler.postDelayed({ listenForCommand(isFollowUp = false) }, 110L)
        }
    }

    private fun listenForCommand(isFollowUp: Boolean) {
        if (!active.get() || !sessionActive) return
        runtime.voice.cancelListening()
        runtime.setStatus(CasperStatus.LISTENING)
        overlay.update(
            CasperStatus.LISTENING,
            if (isFollowUp) "Go ahead — I'm still listening." else "Listening…",
        )
        overlay.setTapAction { openCasper() }
        updateNotification(if (isFollowUp) "Listening for a follow-up" else "CASPER is listening")

        runtime.voice.listen(
            onPartial = { partial ->
                mainHandler.post { overlay.update(CasperStatus.LISTENING, partial.take(180)) }
            },
            onResult = { command ->
                mainHandler.post { handleCommand(command) }
            },
            onError = { error ->
                mainHandler.post {
                    runtime.memory.logActivity("wake_listen_error", error, if (isFollowUp) "timeout" else "error")
                    if (isFollowUp && isQuietTimeout(error)) {
                        finishWakeSession()
                    } else if (isFollowUp) {
                        finishWakeSession()
                    } else {
                        runtime.voice.speak("I didn't catch that.") {
                            mainHandler.post { finishWakeSession() }
                        }
                    }
                }
            },
        )
    }

    private fun handleCommand(command: String) {
        if (!active.get() || !sessionActive) return
        val clean = command.trim()
        if (clean.isBlank()) {
            finishWakeSession()
            return
        }
        if (isConversationEnd(clean)) {
            runtime.voice.cancelListening()
            runtime.voice.speak(if (clean.lowercase(Locale.US).contains("thanks")) "Anytime." else "Got it.") {
                mainHandler.post { finishWakeSession() }
            }
            return
        }

        sessionTurns++
        runtime.setStatus(CasperStatus.THINKING)
        overlay.update(CasperStatus.THINKING, clean.take(180))
        overlay.setTapAction { openCasper() }
        updateNotification("Working: ${clean.take(42)}")
        scope.launch {
            val response = withContext(Dispatchers.IO) { runtime.ask(clean) }
            speakResponse(response)
        }
    }

    private fun speakResponse(response: String) {
        if (!active.get() || !sessionActive) return
        runtime.setStatus(CasperStatus.SPEAKING)
        overlay.update(CasperStatus.SPEAKING, response.take(210))
        overlay.setTapAction {
            if (tapToInterrupt) interruptAndListen() else openCasper()
        }
        updateNotification("CASPER is responding")
        runtime.voice.speak(response) {
            mainHandler.post {
                if (!active.get() || !sessionActive) return@post
                if (sessionTurns >= MAX_CONVERSATION_TURNS) {
                    finishWakeSession()
                } else {
                    mainHandler.postDelayed({ listenForCommand(isFollowUp = true) }, FOLLOW_UP_DELAY_MS)
                }
            }
        }
    }

    private fun interruptAndListen() {
        if (!active.get() || !sessionActive) return
        runtime.voice.interruptSpeech()
        runtime.memory.logActivity("voice_interrupt", "User interrupted CASPER response from floating core", "ok")
        runtime.setStatus(CasperStatus.LISTENING)
        overlay.update(CasperStatus.LISTENING, "Go ahead.")
        mainHandler.postDelayed({ listenForCommand(isFollowUp = true) }, 90L)
    }

    private fun isConversationEnd(value: String): Boolean {
        val text = value.lowercase(Locale.US).trim().trimEnd('.', '!', '?')
        return text in setOf(
            "that's all", "thats all", "never mind", "nevermind", "stop listening",
            "we're good", "were good", "all good", "cancel conversation", "thanks casper",
            "thank you casper", "thanks"
        )
    }

    private fun isQuietTimeout(error: String): Boolean {
        val lower = error.lowercase(Locale.US)
        return lower.contains("no speech") || lower.contains("didn't catch") || lower.contains("timeout")
    }

    private fun finishWakeSession() {
        sessionActive = false
        sessionTurns = 0
        runtime.voice.cancelListening()
        runtime.setStatus(CasperStatus.IDLE)
        overlay.hide()
        updateNotification("Listening locally for “Casper”")
        mainHandler.postDelayed({ startWakeLoop() }, 420L)
    }

    private fun openCasper() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "CASPER Presence",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Keeps CASPER's local wake-word listener available."
                    setShowBadge(false)
                }
            )
        }
    }

    private fun notification(message: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, CasperPresenceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_casper_tile)
            .setContentTitle("CASPER // PRESENCE ONLINE")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        active.set(false)
        sessionActive = false
        manualWakePending = false
        runtime.voice.cancelListening()
        runtime.voice.interruptSpeech()
        wakeEngine.destroy()
        overlay.hide()
        runtime.setStatus(CasperStatus.IDLE)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.casper.ai.action.START_PRESENCE"
        const val ACTION_STOP = "com.casper.ai.action.STOP_PRESENCE"
        const val ACTION_MANUAL_WAKE = "com.casper.ai.action.MANUAL_WAKE"
        private const val CHANNEL_ID = "casper_presence"
        private const val NOTIFICATION_ID = 3201
        private const val MAX_CONVERSATION_TURNS = 4
        private const val FOLLOW_UP_DELAY_MS = 260L
    }
}
