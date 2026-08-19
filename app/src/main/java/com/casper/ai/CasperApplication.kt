package com.casper.ai

import android.app.Application
import com.casper.ai.core.CasperRuntime

class CasperApplication : Application() {
    lateinit var runtime: CasperRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        runtime = CasperRuntime(this)
        runtime.bootstrap()
    }
}
