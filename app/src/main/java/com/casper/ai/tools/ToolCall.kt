package com.casper.ai.tools

import com.casper.ai.permissions.ActionRisk

data class ToolCall(
    val name: String,
    val arguments: Map<String, String> = emptyMap(),
    // New internal helpers may omit the provisional risk because ToolRegistry normalizes every
    // known capability. Fail closed as SENSITIVE rather than accidentally treating an unnormalized
    // or invented call as harmless.
    val risk: ActionRisk = ActionRisk.SENSITIVE,
    val reason: String = ""
)

data class ToolResult(
    val ok: Boolean,
    val output: String
)
