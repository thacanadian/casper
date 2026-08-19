package com.casper.ai.tools

import com.casper.ai.permissions.ActionRisk

data class ToolCall(
    val name: String,
    val arguments: Map<String, String> = emptyMap(),
    val risk: ActionRisk,
    val reason: String = ""
)

data class ToolResult(
    val ok: Boolean,
    val output: String
)
