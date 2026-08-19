package com.casper.ai.agent

import com.casper.ai.permissions.ActionRisk
import com.casper.ai.tools.ToolCall
import org.json.JSONObject
import java.util.Locale

sealed interface AgentDirective {
    data class Final(val message: String) : AgentDirective
    data class UseTool(val call: ToolCall) : AgentDirective

    companion object {
        fun parse(raw: String): AgentDirective {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return Final("")
            val unfenced = trimmed
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val candidate = extractFirstJsonObject(unfenced) ?: unfenced

            return runCatching {
                val json = JSONObject(candidate)
                val kind = json.optString("kind").trim().lowercase(Locale.US)
                val toolName = json.optString("tool").trim()
                when {
                    kind == "tool" || toolName.isNotBlank() -> {
                        require(toolName.isNotBlank()) { "Tool directive did not include a tool name." }
                        val argsJson = json.optJSONObject("arguments") ?: JSONObject()
                        val args = buildMap {
                            val keys = argsJson.keys()
                            while (keys.hasNext()) {
                                val key = keys.next()
                                val value = argsJson.opt(key)
                                put(key, if (value == null || value === JSONObject.NULL) "" else value.toString())
                            }
                        }
                        UseTool(
                            ToolCall(
                                name = toolName,
                                arguments = args,
                                risk = ActionRisk.READ_ONLY,
                                reason = json.optString("reason").trim(),
                            )
                        )
                    }
                    kind == "final" || json.has("message") -> Final(json.optString("message").ifBlank { unfenced })
                    else -> Final(unfenced)
                }
            }.getOrElse { Final(trimmed) }
        }

        /**
         * Local models occasionally emit `Sure — {json}` despite an exact-JSON system
         * instruction. Extract one balanced JSON object while respecting quoted braces.
         * Registry normalization still rejects any invented tool name afterwards.
         */
        private fun extractFirstJsonObject(value: String): String? {
            val start = value.indexOf('{')
            if (start < 0) return null
            var depth = 0
            var inString = false
            var escaped = false
            for (i in start until value.length) {
                val c = value[i]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        c == '\\' -> escaped = true
                        c == '"' -> inString = false
                    }
                    continue
                }
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return value.substring(start, i + 1)
                        if (depth < 0) return null
                    }
                }
            }
            return null
        }
    }
}
