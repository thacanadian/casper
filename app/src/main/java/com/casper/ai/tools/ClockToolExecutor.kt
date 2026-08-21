package com.casper.ai.tools

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import java.util.Locale

/** Real Android Clock timer integration plus CASPER's persistent multi-turn stopwatch. */
class ClockToolExecutor(private val context: Context) {
    private val stopwatch = StopwatchStore(context)

    fun execute(call: ToolCall): ToolResult? = when (call.name) {
        "android.set_timer" -> setTimer(call)
        "android.show_timers" -> launchClockIntent(Intent(AlarmClock.ACTION_SHOW_TIMERS), "Opening your timers.")
        "android.open_clock" -> openClock()
        "android.stopwatch.prepare" -> ToolResult(true, stopwatch.prepare(call.arguments["label"].orEmpty()))
        "android.stopwatch.start" -> ToolResult(true, stopwatch.start())
        "android.stopwatch.stop" -> ToolResult(true, stopwatch.stop())
        "android.stopwatch.status" -> ToolResult(true, stopwatch.status())
        "android.stopwatch.reset" -> ToolResult(true, stopwatch.reset())
        else -> null
    }

    private fun setTimer(call: ToolCall): ToolResult {
        val seconds = call.arguments["seconds"]?.toIntOrNull()?.coerceIn(1, 86_400)
            ?: parseDurationSeconds(call.arguments["duration"].orEmpty())
            ?: return ToolResult(false, "I need a timer duration, like 10 minutes or 90 seconds.")
        val label = call.arguments["label"].orEmpty().ifBlank { "CASPER" }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ToolResult(true, "Started ${formatDuration(seconds)} in your Clock app${if (label == "CASPER") "." else " for $label."}")
        }.getOrElse {
            ToolResult(false, "Your installed Clock app didn't accept Android's timer command: ${it.message ?: "unknown error"}.")
        }
    }

    private fun openClock(): ToolResult {
        val packages = listOf(
            "com.sec.android.app.clockpackage", // Samsung Clock
            "com.google.android.deskclock",
        )
        packages.forEach { packageName ->
            context.packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
                return runCatching {
                    context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    ToolResult(true, "Opening Clock.")
                }.getOrElse { ToolResult(false, "I couldn't open Clock: ${it.message}") }
            }
        }
        return launchClockIntent(Intent(AlarmClock.ACTION_SHOW_ALARMS), "Opening Clock.")
    }

    private fun launchClockIntent(intent: Intent, success: String): ToolResult = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ToolResult(true, success)
    }.getOrElse { ToolResult(false, "I couldn't open the Clock app: ${it.message ?: "unknown error"}.") }

    private fun parseDurationSeconds(raw: String): Int? {
        val text = raw.lowercase(Locale.US).trim()
        if (text.isBlank()) return null
        var total = 0L
        Regex("(\\d+)\\s*(hours?|hrs?|hr|h)\\b").findAll(text).forEach { total += it.groupValues[1].toLong() * 3600L }
        Regex("(\\d+)\\s*(minutes?|mins?|min|m)\\b").findAll(text).forEach { total += it.groupValues[1].toLong() * 60L }
        Regex("(\\d+)\\s*(seconds?|secs?|sec|s)\\b").findAll(text).forEach { total += it.groupValues[1].toLong() }
        return total.takeIf { it in 1..86_400 }?.toInt()
    }

    private fun formatDuration(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return buildList {
            if (h > 0) add("$h ${if (h == 1) "hour" else "hours"}")
            if (m > 0) add("$m ${if (m == 1) "minute" else "minutes"}")
            if (s > 0) add("$s ${if (s == 1) "second" else "seconds"}")
        }.joinToString(" ")
    }
}
