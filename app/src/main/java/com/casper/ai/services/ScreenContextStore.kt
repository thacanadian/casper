package com.casper.ai.services

object ScreenContextStore {
    @Volatile var service: CasperAccessibilityService? = null
}
