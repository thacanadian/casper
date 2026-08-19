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
import com.casper.ai.core.CasperStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

class CasperPresenceService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val active = AtomicBoolean(false)

    private val runtime by lazy { (application as CasperApplication).runtime }
    private val models by lazy { WakeWordModelManager(this) }
    private val wakeEngine by lazy { SherpaWakeWordEngine(this, models) }
    private val overlay by lazy { FloatingCoreOverlay(this) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                active.set(false)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        active.set(true)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification("CASPER presence is starting…"),
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
        )
        prepareAndListen()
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
            updateNotification("Listening locally for “Casper”")
            startWakeLoop()
        }
    }

    private fun startWakeLoop() {
        if (!active.get() || wakeEngine.isRunning()) return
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
        runtime.memory.logActivity("wake_word", keyword, "ok")
        runtime.setStatus(CasperStatus.LISTENING)
        overlay.show(CasperStatus.LISTENING) { openCasper() }
        updateNotification("CASPER is awake")

        val acknowledgement = listOf("Yes?", "What's up?", "Yeah?").random()
        runtime.voice.speak(acknowledgement) {
            mainHandler.postDelayed({ listenForCommand() }, 120L)
        }
    }

    private fun listenForCommand() {
        if (!active.get()) return
        runtime.setStatus(CasperStatus.LISTENING)
        overlay.update(CasperStatus.LISTENING)
        runtime.voice.listen(
            onPartial = { },
            onResult = { command ->
                runtime.setStatus(CasperStatus.THINKING)
                overlay.update(CasperStatus.THINKING)
                updateNotification("Working: ${command.take(42)}")
                scope.launch {
                    val response = withContext(Dispatchers.IO) { runtime.ask(command) }
                    runtime.setStatus(CasperStatus.SPEAKING)
                    overlay.update(CasperStatus.SPEAKING)
                    runtime.voice.speak(response) {
                        mainHandler.post { finishWakeSession() }
                    }
                }
            },
            onError = { error ->
                runtime.memory.logActivity("wake_listen_error", error, "error")
                runtime.voice.speak("I didn't catch that.") {
                    mainHandler.post { finishWakeSession() }
                }
            },
        )
    }

    private fun finishWakeSession() {
        runtime.setStatus(CasperStatus.IDLE)
        overlay.hide()
        updateNotification("Listening locally for “Casper”")
        mainHandler.postDelayed({ startWakeLoop() }, 450L)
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
            .setSmallIcon(com.casper.ai.R.drawable.ic_casper)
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
        private const val CHANNEL_ID = "casper_presence"
        private const val NOTIFICATION_ID = 3201
    }
}
