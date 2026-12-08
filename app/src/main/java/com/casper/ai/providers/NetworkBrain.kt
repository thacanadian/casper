package com.casper.ai.providers

import android.content.Context
import com.casper.ai.ai.CasperBrain
import com.casper.ai.security.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Network history contains only turns explicitly sent in this consent session; stored personal context stays on device. */
class NetworkBrain(context: Context, private val auth: ChatGptAuth) : CasperBrain {
    private val config = ProviderConfig(context)
    private val secrets = SecretStore(context)
    private val turnMutex = Mutex()
    private var historyKey = ""
    private val history = ArrayDeque<Pair<String, String>>()
    override suspend fun respond(system: String, prompt: String, memoryContext: String): String = turnMutex.withLock { withContext(Dispatchers.IO) {
        check(!config.localOnly) { "Local-only mode is enabled. Select a local model or allow sending the current message in Connections." }
        val key = "${config.selected}|${config.endpoint}|${config.model}|${auth.account()}|${config.consentGeneration}"
        if (historyKey != key) { history.clear(); historyKey = key }
        val turns = JSONArray()
        history.forEach { (role, content) -> turns.put(JSONObject().put("role", role).put("content", content)) }
        turns.put(JSONObject().put("role", "user").put("content", prompt))
        val answer = if (config.selected == "chatgpt") {
            val token = auth.accessToken()
            val models = auth.models(token)
            val model = config.model.takeIf { it in models } ?: models.firstOrNull() ?: error("No ChatGPT models available for this account.")
            val body = JSONObject().put("model", model).put("store", false).put("stream", true)
                .put("instructions", PERSONALITY).put("input", turns)
            val c = ProviderHttp.request("https://api.openai.com/v1/responses", token, body.toString())
            try { ProviderHttp.checkStatus(c); c.inputStream.bufferedReader().use(ResponseStream::read) } finally { c.disconnect() }
        } else {
            check(config.selected == "ollama") { "OpenClaw is not enabled until its server-side tools and model billing are verified. Use Ollama directly for now." }
            EndpointPolicy.validate(config.endpoint)
            check(config.model.isNotBlank()) { "Set your installed Ollama model in Connections." }
            check(!config.model.endsWith(":cloud") && !config.model.contains("-cloud")) { "Choose an installed local Ollama model; cloud models are disabled." }
            val details = ProviderHttp.json(config.endpoint + "/api/show", secrets.get("ollama_token"), JSONObject().put("model", config.model).toString())
            check(details.optString("remote_host").isBlank() && details.optString("remote_model").isBlank()) { "This Ollama model uses a remote provider. Select a local model." }
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", PERSONALITY))
            for (i in 0 until turns.length()) messages.put(turns.getJSONObject(i))
            val body = JSONObject().put("model", config.model).put("stream", false).put("messages", messages)
            val json = ProviderHttp.json(config.endpoint + "/api/chat", secrets.get("ollama_token"), body.toString())
            check(json.optBoolean("done")) { "Ollama did not finish the response." }
            json.optJSONObject("message")?.optString("content")?.trim()?.takeIf { it.isNotEmpty() } ?: error("Ollama returned no text.")
        }
        history.addLast("user" to prompt.take(6000))
        history.addLast("assistant" to answer.take(6000))
        while (history.size > 8) history.removeFirst()
        answer
    } }
    companion object {
        const val PERSONALITY = "You are CASPER, Noah's chill young-professional assistant. Match casual or executive tone to the task. Be concise, direct and honest. Never call him sir. You have no phone tools in this conversation: never claim you performed an action. Personal memory stays on his device and is not included here."
    }
}
