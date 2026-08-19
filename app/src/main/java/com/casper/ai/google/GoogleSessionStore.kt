package com.casper.ai.google

import android.content.Context
import com.casper.ai.security.SecretStore

class GoogleSessionStore(context: Context) {
    data class Session(
        val accountEmail: String?,
        val grantedScopes: Set<String>,
        val connectedAt: Long,
    )

    private val secrets = SecretStore(context.applicationContext)
    private val prefs = context.applicationContext.getSharedPreferences("casper_google_session", Context.MODE_PRIVATE)

    fun accessToken(): String? = secrets.get(SecretStore.GOOGLE_ACCESS_TOKEN)

    fun session(): Session? {
        if (!hasToken()) return null
        val scopes = prefs.getStringSet(KEY_SCOPES, emptySet())?.toSet().orEmpty()
        return Session(
            accountEmail = prefs.getString(KEY_EMAIL, null),
            grantedScopes = scopes,
            connectedAt = prefs.getLong(KEY_CONNECTED_AT, 0L),
        )
    }

    fun hasReadAccess(): Boolean = hasToken() && GoogleScopes.readOnlyStrings.all { session()?.grantedScopes?.contains(it) == true }

    fun hasFullCapability(): Boolean = hasToken() && GoogleScopes.allStrings.all { session()?.grantedScopes?.contains(it) == true }

    /** v0.5 treats a fully upgraded token as the healthy connected state. */
    fun isConnected(): Boolean = hasFullCapability()

    fun save(accessToken: String, accountEmail: String?, grantedScopes: Collection<String>) {
        secrets.put(SecretStore.GOOGLE_ACCESS_TOKEN, accessToken)
        prefs.edit()
            .putString(KEY_EMAIL, accountEmail)
            .putStringSet(KEY_SCOPES, grantedScopes.toSet())
            .putLong(KEY_CONNECTED_AT, System.currentTimeMillis())
            .apply()
    }

    fun markTokenStale() {
        secrets.remove(SecretStore.GOOGLE_ACCESS_TOKEN)
    }

    fun clear() {
        secrets.remove(SecretStore.GOOGLE_ACCESS_TOKEN)
        prefs.edit().clear().apply()
    }

    private fun hasToken(): Boolean = secrets.has(SecretStore.GOOGLE_ACCESS_TOKEN)

    companion object {
        private const val KEY_EMAIL = "account_email"
        private const val KEY_SCOPES = "granted_scopes"
        private const val KEY_CONNECTED_AT = "connected_at"
    }
}
