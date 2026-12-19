package com.casper.ai.providers

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DirectChatGptClientTest {
    @Test fun sendsPlanTokenAndExplicitTurnsDirectlyToOpenAI() {
        var calls = 0
        val turns = JSONArray().put(JSONObject().put("role", "user").put("content", "Hello CASPER"))
        val client = DirectChatGptClient { url, token, body ->
            calls++
            assertEquals("https://api.openai.com/v1/responses", url)
            assertEquals("test-plan-token", token)
            val json = JSONObject(body)
            assertEquals("account-model", json.getString("model"))
            assertFalse(json.getBoolean("store"))
            assertTrue(json.getBoolean("stream"))
            assertEquals(turns.toString(), json.getJSONArray("input").toString())
            assertFalse(json.has("memoryContext"))
            "Connected"
        }
        assertEquals("Connected", client.respond("test-plan-token", "account-model", turns))
        assertEquals(1, calls)
    }
    @Test fun authorizationFailureDoesNotRetryOrUseAnotherProvider() {
        var calls = 0
        val client = DirectChatGptClient { _, _, _ -> calls++; error("Authorization rejected") }
        val result = runCatching { client.respond("test-token", "account-model", JSONArray()) }
        assertEquals("Authorization rejected", result.exceptionOrNull()?.message)
        assertEquals(1, calls)
    }
    @Test fun missingCredentialsNeverSendARequest() {
        var calls = 0
        val client = DirectChatGptClient { _, _, _ -> calls++; "unexpected" }
        assertTrue(runCatching { client.respond("", "account-model", JSONArray()) }.isFailure)
        assertEquals(0, calls)
    }
}
