package com.casper.ai.agent

import com.casper.ai.tools.ToolCall

data class AgentCheckpoint(
    val userRequest: String,
    val memoryContext: String,
    val scratch: String,
    val nextStep: Int,
)

class ConfirmationRequiredException(
    val call: ToolCall,
    val explanation: String,
    val checkpoint: AgentCheckpoint? = null,
) : RuntimeException(explanation)
