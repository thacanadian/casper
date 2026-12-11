package com.casper.ai.providers

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.casper.ai.security.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/** Official SIWC dynamic registration. No API keys, embedded login, cookies or backend-api. */
class ChatGptAuth(private val context: Context) {
    private val vault = SecretStore(context)
    private val prefs = context.getSharedPreferences("casper_chatgpt_host", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private fun record(): JSONObject = JSONObject(vault.get("chatgpt_session") ?: "{}")
    fun connected(): Boolean = record().optString("access_token").isNotBlank()
    fun account(): String = record().optString("email").ifBlank { "Not connected" }
    private fun host(): String = prefs.getString("host_id", null) ?: "urn:uuid:${UUID.randomUUID()}".also {
        check(prefs.edit().putString("host_id", it).commit())
    }
    suspend fun signIn(): Unit = mutex.withLock { withContext(Dispatchers.IO) {
        val old = record()
        val client = old.optString("client_id").ifBlank { prefs.getString("pending_client_id", null) ?: "dynamic_agent_client" }
        val state = random(); val nonce = random(); val verifier = random()
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 1000
            val redirect = "http://127.0.0.1:${server.localPort}/auth/callback"
            val params = linkedMapOf(
                "client_id" to client, "ext_agent_host_id" to host(), "response_type" to "code",
                "redirect_uri" to redirect, "scope" to "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct",
                "resource" to RESOURCE, "state" to state, "nonce" to nonce,
                "code_challenge_method" to "S256", "code_challenge" to Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
            )
            if (client == "dynamic_agent_client") params["agent_name_hint"] = "CASPER"
            else old.optString("id_token").takeIf { it.isNotBlank() }?.let { params["id_token_hint"] = it }
            withContext(Dispatchers.Main) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://auth.openai.com/api/accounts/authorize?" + form(params))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            val deadline = System.currentTimeMillis() + 300_000
            var callback: Uri? = null
            while (callback == null && System.currentTimeMillis() < deadline) {
                currentCoroutineContext().ensureActive()
                val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                socket.use {
                    it.soTimeout = 3000
                    val line = it.getInputStream().bufferedReader().readLine().orEmpty()
                    val parts = line.split(' ')
                    val uri = if (parts.size == 3 && parts[0] == "GET" && parts[1].length < 16_384) Uri.parse(parts[1]) else null
                    val valid = uri?.path == "/auth/callback" && uri.getQueryParameter("state") == state
                    val page = if(valid) "Return to CASPER to finish connecting." else "Invalid callback. Return to CASPER and retry."
                    val bytes = page.toByteArray()
                    it.getOutputStream().write(("HTTP/1.1 ${if(valid) "200 OK" else "400 Bad Request"}\r\nContent-Type: text/plain\r\nCache-Control: no-store\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray() + bytes)
                    if(valid) callback = uri
                }
            }
            val result = callback ?: error("Sign-in timed out. Return to CASPER and retry.")
            check(result.getQueryParameter("error") == null) { "ChatGPT sign-in was declined. No connection was saved." }
            val issued = result.getQueryParameter("client_id") ?: client
            check(issued != "dynamic_agent_client" && issued.isNotBlank()) { "ChatGPT did not register this client." }
            check(client == "dynamic_agent_client" || issued == client) { "ChatGPT registration mismatch." }
            check(prefs.edit().putString("pending_client_id", issued).commit())
            val code = result.getQueryParameter("code")?.takeIf { it.isNotBlank() } ?: error("Missing authorization code.")
            val tokens = ProviderHttp.json(TOKEN, body = form(mapOf("grant_type" to "authorization_code", "client_id" to issued,
                "code" to code, "code_verifier" to verifier, "redirect_uri" to redirect, "resource" to RESOURCE)), form = true)
            val identity = IdTokenValidator.verify(tokens.getString("id_token"), ProviderHttp.json("https://auth.openai.com/.well-known/jwks.json"), issued, nonce)
            if (old.optString("subject").isNotBlank()) check(old.getString("subject") == identity.getString("sub")) { "Account mismatch; reconnect the original account." }
            check(tokens.optString("token_type").equals("Bearer", true)) { "Unsupported token type." }
            check(tokens.optString("scope").split(' ').contains("chatgpt.tokens.use.direct")) { "ChatGPT plan use was not authorized. Enable plan sharing and reconnect." }
            check(tokens.optString("access_token").isNotBlank()) { "Missing access token." }
            tokens.put("client_id", issued).put("subject", identity.getString("sub")).put("email", identity.optString("email"))
                .put("expires_at", System.currentTimeMillis() + tokens.getLong("expires_in") * 1000)
            vault.put("chatgpt_session", tokens.toString())
        }
    } }
    suspend fun accessToken(): String = mutex.withLock { withContext(Dispatchers.IO) {
        val data = record()
        check(data.optString("scope").split(' ').contains("chatgpt.tokens.use.direct")) { "Connect your ChatGPT plan in Connections first." }
        if (data.optLong("expires_at") < System.currentTimeMillis() + 60_000) {
            val refresh = data.optString("refresh_token").takeIf { it.isNotBlank() } ?: error("Reconnect ChatGPT; your session expired.")
            val next = ProviderHttp.json(TOKEN, body = form(mapOf("grant_type" to "refresh_token", "client_id" to data.getString("client_id"), "refresh_token" to refresh, "resource" to RESOURCE)), form = true)
            check(next.optString("access_token").isNotBlank()) { "Reconnect ChatGPT; refresh failed." }
            for (key in listOf("access_token", "refresh_token", "scope", "id_token")) if (next.has(key)) data.put(key, next.get(key))
            data.put("expires_at", System.currentTimeMillis() + next.getLong("expires_in") * 1000)
            vault.put("chatgpt_session", data.toString())
        }
        check(data.optString("scope").split(' ').contains("chatgpt.tokens.use.direct")) { "ChatGPT plan permission was revoked." }
        data.getString("access_token")
    } }
    suspend fun models(token: String? = null): List<String> = withContext(Dispatchers.IO) {
        val models = ProviderHttp.json("https://api.openai.com/v1/models", token ?: accessToken()).getJSONArray("models")
        (0 until models.length()).map { models.getJSONObject(it) }.filter { it.optString("visibility") == "list" }.map { it.getString("slug") }
    }
    suspend fun signOut(): String = mutex.withLock { withContext(Dispatchers.IO) {
        val data = record()
        val revoked = runCatching {
            val endpoint = ProviderHttp.json("https://auth.openai.com/.well-known/openid-configuration").getString("revocation_endpoint")
            check(java.net.URI(endpoint).host == "auth.openai.com" && endpoint.startsWith("https://"))
            val c = ProviderHttp.request(endpoint, body = form(mapOf("token" to data.getString("refresh_token"), "client_id" to data.getString("client_id"), "token_type_hint" to "refresh_token")), form = true)
            try { ProviderHttp.checkStatus(c) } finally { c.disconnect() }
        }.isSuccess
        for (key in listOf("access_token", "refresh_token", "id_token", "scope", "expires_at")) data.remove(key)
        vault.put("chatgpt_session", data.toString())
        if(revoked) "Signed out." else "Signed out locally. Remote revocation could not be confirmed; disconnect CASPER in ChatGPT Settings → Usage."
    } }
    companion object {
        private const val RESOURCE = "https://api.openai.com/v1"
        private const val TOKEN = "https://auth.openai.com/api/accounts/oauth/token"
        private fun random(): String = ByteArray(32).also(SecureRandom()::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        private fun form(params: Map<String,String>) = params.entries.joinToString("&") { URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8") }
    }
}
