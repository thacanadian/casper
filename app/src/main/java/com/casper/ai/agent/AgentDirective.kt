package com.casper.ai.agent

import com.casper.ai.permissions.ActionRisk
import com.casper.ai.tools.ToolCall
import org.json.JSONObject

sealed interface AgentDirective {
    data class Final(val message: String) : AgentDirective
    data class UseTool(val call: ToolCall) : AgentDirective

    companion object {
        fun parse(raw: String): AgentDirective {
            val cleaned = raw.trim()
                .removePrefix("```json").removePrefix("```")
                .removeSuffix("```").trim()
            return runCatching {
                val json = JSONObject(cleaned)
                when (json.optString("kind")) {
                    "tool" -> {
                        val argsJson = json.optJSONObject("arguments") ?: JSONObject()
                        val args = buildMap {
                            val keys = argsJson.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                put(key, argsJson.opt(key)?.toString().orEmpty())
                            }
                        }
                        UseTool(
                            ToolCall(
                                name = json.getString("tool"),
                                arguments = args,
                                risk = ActionRisk.READ_ONLY,
                                reason = json.optString("reason")
                            )
                        )
                    }
                    else -> Final(json.optString("message").ifBlank { cleaned })
                }
            }.getOrElse { Final(raw.trim()) }
        }
    }
}
