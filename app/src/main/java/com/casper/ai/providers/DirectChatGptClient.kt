package com.casper.ai.providers

import org.json.JSONArray
import org.json.JSONObject

/** ChatGPT plan inference always uses OpenAI directly; no server URL or Ollama configuration. */
class DirectChatGptClient(
    private val send: (String, String, String) -> String = { url, token, body ->
        val connection = ProviderHttp.request(url, token, body)
        try {
            ProviderHttp.checkStatus(connection)
            connection.inputStream.bufferedReader().use(ResponseStream::read)
        } finally { connection.disconnect() }
    }
) {
    fun respond(token: String, model: String, turns: JSONArray): String {
        require(token.isNotBlank()) { "Sign in to ChatGPT first." }
        require(model.isNotBlank()) { "No ChatGPT model is available." }
        val body = JSONObject().put("model", model).put("store", false).put("stream", true)
            .put("instructions", NetworkBrain.PERSONALITY).put("input", turns)
        return send("https://api.openai.com/v1/responses", token, body.toString())
    }
}
