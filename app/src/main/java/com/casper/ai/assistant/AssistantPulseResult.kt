package com.casper.ai.assistant

data class AssistantPulseResult(
    val created: Boolean,
    val insightId: Long? = null,
    val title: String = "",
    val body: String = "",
    val priority: String = "normal",
    val shouldNotify: Boolean = false,
    val reason: String = "",
)
