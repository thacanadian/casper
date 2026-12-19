package com.casper.ai.providers

import android.content.Context

class ProviderConfig(context: Context) {
    private val prefs = context.getSharedPreferences("casper_providers_v1", Context.MODE_PRIVATE)
    var selected: String
        get() = prefs.getString("selected", "local") ?: "local"
        set(value) { require(value in setOf("local", "chatgpt", "ollama", "openclaw", "vercel")); prefs.edit().putString("selected", value).apply() }
    var localOnly: Boolean
        get() = prefs.getBoolean("localOnly", true)
        set(value) { prefs.edit().putBoolean("localOnly", value).putLong("consentGeneration", System.currentTimeMillis()).apply() }
    val consentGeneration: Long get() = prefs.getLong("consentGeneration", 0L)
    var endpoint: String
        get() {
            val provider = selected
            val default = if (provider == "vercel") "https://casper-theta-rosy.vercel.app" else ""
            return prefs.getString("$provider.endpoint", default) ?: default
        }
        set(value) { EndpointPolicy.validate(value); prefs.edit().putString("$selected.endpoint", value.trimEnd('/')).apply() }
    var model: String
        get() = prefs.getString("$selected.model", "") ?: ""
        set(value) { prefs.edit().putString("$selected.model", value.trim()).apply() }
}

object EndpointPolicy {
    fun validate(value: String) {
        val uri = java.net.URI(value)
        require(uri.userInfo == null && uri.query == null && uri.fragment == null) { "Use a server URL without credentials, query or fragment." }
        require(!uri.host.isNullOrBlank()) { "Enter the server URL." }
        require(uri.scheme == "https" || (uri.scheme == "http" && uri.host == "127.0.0.1")) {
            "Use HTTPS for your private server, or an encrypted tunnel ending at http://127.0.0.1."
        }
    }
}
