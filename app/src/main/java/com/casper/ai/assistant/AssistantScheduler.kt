package com.casper.ai.assistant

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object AssistantScheduler {
    private const val UNIQUE_PERIODIC = "casper.actual_assistant.pulse"
    private const val UNIQUE_IMMEDIATE = "casper.actual_assistant.pulse.now"

    fun sync(context: Context, enabled: Boolean, intervalMinutes: Int = 60, runImmediately: Boolean = false) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            workManager.cancelUniqueWork(UNIQUE_PERIODIC)
            workManager.cancelUniqueWork(UNIQUE_IMMEDIATE)
            return
        }

        val safeInterval = intervalMinutes.coerceIn(15, 360).toLong()
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()
        val periodic = PeriodicWorkRequestBuilder<AssistantPulseWorker>(safeInterval, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .addTag("casper-assistant")
            .build()
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic,
        )
        if (runImmediately) runNow(context)
    }

    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<AssistantPulseWorker>()
            .addTag("casper-assistant-now")
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_IMMEDIATE,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }
}
