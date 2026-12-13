package com.casper.ai.google

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest

class GoogleAuthorizationManager(private val store: GoogleSessionStore) {
    private var pendingRequestedScopes: List<String>? = null

    data class Connected(
        val accountEmail: String?,
        val grantedScopes: Set<String>,
    )

    /**
     * Request the complete CASPER Workspace capability set. Read operations remain
     * automatic; mutation still goes through CASPER's independent confirmation gate.
     */
    fun authorize(
        activity: Activity,
        onResolution: (PendingIntent) -> Unit,
        onConnected: (Connected) -> Unit,
        onError: (String) -> Unit,
    ) {
        val requestedScopes = if (store.session() == null || store.hasFullCapability()) {
            GoogleScopes.readOnly
        } else {
            GoogleScopes.all
        }
        pendingRequestedScopes = requestedScopes.map { it.scopeUri }
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(requestedScopes)
            .build()

        Identity.getAuthorizationClient(activity)
            .authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pending = result.pendingIntent
                    if (pending != null) onResolution(pending)
                    else onError("Google authorization needs user consent, but Android returned no consent screen.")
                } else {
                    pendingRequestedScopes = null
                    saveResult(result, requestedScopes.map { it.scopeUri }).fold(
                        onSuccess = onConnected,
                        onFailure = { onError(it.message ?: "Google authorization returned no usable access token.") },
                    )
                }
            }
            .addOnFailureListener { error ->
                onError(error.message ?: "Google authorization failed.")
            }
    }

    fun consumeResolution(activity: Activity, data: Intent?): Result<Connected> = runCatching {
        val result = Identity.getAuthorizationClient(activity)
            .getAuthorizationResultFromIntent(requireNotNull(data) { "Google returned no authorization data." })
        // Keep the exact scope set from before the external consent activity opened.
        val requestedScopes = pendingRequestedScopes
            ?: if (store.session() == null || store.hasFullCapability()) GoogleScopes.readOnlyStrings else GoogleScopes.allStrings
        pendingRequestedScopes = null
        saveResult(result, requestedScopes).getOrThrow()
    }

    fun disconnect(
        activity: Activity,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val request = RevokeAccessRequest.builder()
            .setScopes(GoogleScopes.all)
            .build()
        Identity.getAuthorizationClient(activity)
            .revokeAccess(request)
            .addOnSuccessListener {
                store.clear()
                onDone()
            }
            .addOnFailureListener { error ->
                // Keep the local token if Google could not revoke it so the UI does not claim a clean disconnect.
                onError(error.message ?: "Google access could not be revoked.")
            }
    }

    private fun saveResult(result: AuthorizationResult, requestedScopes: Collection<String>): Result<Connected> = runCatching {
        val token = result.accessToken?.trim().orEmpty()
        require(token.isNotBlank()) { "Google did not return an access token." }
        val scopes = result.grantedScopes?.toSet().orEmpty()
        val missing = requestedScopes.filterNot(scopes::contains)
        require(missing.isEmpty()) {
            "Google connection is missing ${missing.size} requested permission${if (missing.size == 1) "" else "s"}. Reconnect and approve the new CASPER v0.5 permissions."
        }
        val email = result.toGoogleSignInAccount()?.email
        store.save(token, email, scopes)
        Connected(email, scopes)
    }
}
