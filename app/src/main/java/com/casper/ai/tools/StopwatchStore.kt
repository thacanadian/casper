package com.casper.ai.tools

import android.content.Context
import android.os.SystemClock
import java.util.Locale

/** Small crash-safe stopwatch state used by natural multi-turn requests such as "time me" → "start". */
class StopwatchStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isPrepared(): Boolean = prefs.getBoolean(KEY_PREPARED, false)
    fun isRunning(): Boolean = prefs.getBoolean(KEY_RUNNING, false)

    fun prepare(label: String = ""): String {
        if (isRunning()) return "Stopwatch is already running at ${format(elapsedMs())}."
        prefs.edit()
            .putBoolean(KEY_PREPARED, true)
            .putBoolean(KEY_RUNNING, false)
            .putLong(KEY_ACCUMULATED, 0L)
            .putString(KEY_LABEL, label.trim())
            .apply()
        return "Okay bet dude, lmk when to start the stopwatch."
    }

    fun start(): String {
        if (isRunning()) return "Already running — ${format(elapsedMs())} so far."
        prefs.edit()
            .putBoolean(KEY_PREPARED, true)
            .putBoolean(KEY_RUNNING, true)
            .putLong(KEY_STARTED_ELAPSED, SystemClock.elapsedRealtime())
            .apply()
        val label = prefs.getString(KEY_LABEL, "").orEmpty()
        return if (label.contains("run", ignoreCase = true)) "Got you. Stopwatch started — go cook 🔥" else "Got you. Stopwatch started."
    }

    fun stop(): String {
        if (!isRunning()) {
            val elapsed = elapsedMs()
            return if (elapsed > 0) "Stopwatch is already stopped at ${format(elapsed)}." else "The stopwatch isn't running."
        }
        val total = elapsedMs()
        prefs.edit()
            .putBoolean(KEY_RUNNING, false)
            .putBoolean(KEY_PREPARED, false)
            .putLong(KEY_ACCUMULATED, total)
            .remove(KEY_STARTED_ELAPSED)
            .apply()
        return "Stopped it — ${format(total)}."
    }

    fun status(): String {
        val elapsed = elapsedMs()
        return when {
            isRunning() -> "Stopwatch is running: ${format(elapsed)} elapsed."
            isPrepared() -> "Stopwatch is ready. Say start when you're ready."
            elapsed > 0 -> "Last stopwatch time: ${format(elapsed)}."
            else -> "No stopwatch is running right now."
        }
    }

    fun reset(): String {
        prefs.edit()
            .putBoolean(KEY_RUNNING, false)
            .putBoolean(KEY_PREPARED, false)
            .putLong(KEY_ACCUMULATED, 0L)
            .remove(KEY_STARTED_ELAPSED)
            .remove(KEY_LABEL)
            .apply()
        return "Stopwatch reset."
    }

    private fun elapsedMs(): Long {
        val accumulated = prefs.getLong(KEY_ACCUMULATED, 0L).coerceAtLeast(0L)
        if (!isRunning()) return accumulated
        val started = prefs.getLong(KEY_STARTED_ELAPSED, 0L)
        val now = SystemClock.elapsedRealtime()
        if (started <= 0L || now < started) {
            // elapsedRealtime resets after reboot; never report a huge/negative phantom session.
            prefs.edit().putBoolean(KEY_RUNNING, false).putBoolean(KEY_PREPARED, false).remove(KEY_STARTED_ELAPSED).apply()
            return accumulated
        }
        return accumulated + (now - started)
    }

    private fun format(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        else String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    companion object {
        private const val PREFS = "casper_stopwatch_v1"
        private const val KEY_PREPARED = "prepared"
        private const val KEY_RUNNING = "running"
        private const val KEY_STARTED_ELAPSED = "started_elapsed"
        private const val KEY_ACCUMULATED = "accumulated_ms"
        private const val KEY_LABEL = "label"
    }
}
