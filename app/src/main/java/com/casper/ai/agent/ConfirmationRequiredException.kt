package com.casper.ai.agent

import com.casper.ai.tools.ToolCall

class ConfirmationRequiredException(
    val call: ToolCall,
    val explanation: String
) : RuntimeException(explanation)
