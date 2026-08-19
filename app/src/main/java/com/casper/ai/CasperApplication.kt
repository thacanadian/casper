package com.casper.ai

import android.app.Application
import com.casper.ai.assistant.AssistantScheduler
import com.casper.ai.core.CasperRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CasperApplication : Application() {
    lateinit var runtime: CasperRuntime
        private set

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        runtime = CasperRuntime(this)
        runtime.bootstrap()

        // v0.4 already exposed the assistant-mode preference. v0.5 gives that stored
        // preference real behavior without requiring the user to toggle it again.
        startupScope.launch {
            if (runtime.preferences.isAssistantModeEnabled()) {
                AssistantScheduler.sync(
                    context = this@CasperApplication,
                    enabled = true,
                    intervalMinutes = runtime.preferences.assistantPulseMinutesNow(),
                    runImmediately = true,
                )
            }
        }
    }
}
