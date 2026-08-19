package com.casper.ai.assistant

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.casper.ai.CasperApplication

class AssistantPulseWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? CasperApplication ?: return Result.failure()
        val runtime = app.runtime
        if (!runtime.preferences.isAssistantModeEnabled()) return Result.success()

        return runCatching {
            val pulse = runtime.runAssistantPulse(background = true)
            if (pulse.shouldNotify) AssistantNotifier.publish(applicationContext, pulse)
            runtime.memory.logActivity(
                "assistant_pulse",
                pulse.reason.ifBlank { if (pulse.created) "New proactive insight ${pulse.insightId}" else "No new signal" },
                "ok",
            )
            Result.success()
        }.getOrElse { error ->
            runtime.memory.logActivity("assistant_pulse", error.message ?: "Assistant pulse failed", "error")
            if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }
}
