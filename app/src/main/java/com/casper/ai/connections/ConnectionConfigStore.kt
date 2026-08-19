package com.casper.ai.connections

import android.content.Context

/**
 * Public/non-secret connection metadata. OAuth client IDs are intentionally not treated as
 * secrets; provider access/refresh tokens remain in SecretStore/Android Keystore.
 *
 * CASPER keeps this layer separate from provider tokens so the normal Connections UI can be a
 * simple CONNECT / DISCONNECT surface while one-time developer provisioning stays tucked under
 * Advanced Connections.
 */
class ConnectionConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * GitHub Device Flow only needs a public OAuth client ID. CASPER owns one, so normal installs
     * should never require users to paste it. A manually saved value still overrides the bundled
     * public ID for development/testing.
     */
    var githubClientId: String
        get() = prefs.getString(KEY_GITHUB_CLIENT_ID, "").orEmpty().ifBlank { DEFAULT_GITHUB_CLIENT_ID }
        set(value) { prefs.edit().putString(KEY_GITHUB_CLIENT_ID, value.trim()).apply() }

    var oauthBrokerBaseUrl: String
        get() = prefs.getString(KEY_BROKER_URL, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_BROKER_URL, value.trim().trimEnd('/')).apply() }

    var microsoftClientId: String
        get() = prefs.getString(KEY_MICROSOFT_CLIENT_ID, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_MICROSOFT_CLIENT_ID, value.trim()).apply() }

    var spotifyClientId: String
        get() = prefs.getString(KEY_SPOTIFY_CLIENT_ID, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_SPOTIFY_CLIENT_ID, value.trim()).apply() }

    fun clearProvider(provider: String) {
        when (provider.lowercase()) {
            // Clearing the GitHub override falls back to CASPER's bundled public OAuth identity.
            "github" -> prefs.edit().remove(KEY_GITHUB_CLIENT_ID).apply()
            "microsoft" -> microsoftClientId = ""
            "spotify" -> spotifyClientId = ""
        }
    }

    companion object {
        const val DEFAULT_GITHUB_CLIENT_ID = "Ov23lijbbaAxjmQwvw9d"
        private const val PREFS = "casper_connection_config_v1"
        private const val KEY_GITHUB_CLIENT_ID = "github_oauth_client_id"
        private const val KEY_BROKER_URL = "oauth_broker_base_url"
        private const val KEY_MICROSOFT_CLIENT_ID = "microsoft_oauth_client_id"
        private const val KEY_SPOTIFY_CLIENT_ID = "spotify_oauth_client_id"
    }
}
