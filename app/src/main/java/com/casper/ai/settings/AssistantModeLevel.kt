package com.casper.ai.settings

/**
 * v0.9 assistant behavior levels. These are intentionally separate from wake-word Presence.
 * A user can keep voice Presence on while keeping proactive/autonomous behavior constrained.
 */
enum class AssistantModeLevel(
    val label: String,
    val proactive: Boolean,
    val autonomousWrites: Boolean,
    val toolsEnabled: Boolean,
) {
    OFF("Off", proactive = false, autonomousWrites = false, toolsEnabled = false),
    ASK_ONLY("Ask Only", proactive = false, autonomousWrites = false, toolsEnabled = true),
    ASSISTANT("Assistant", proactive = true, autonomousWrites = false, toolsEnabled = true),
    AUTONOMOUS("Autonomous", proactive = true, autonomousWrites = true, toolsEnabled = true),
    ;

    companion object {
        fun fromStored(value: String?): AssistantModeLevel? = entries.firstOrNull {
            it.name.equals(value?.trim(), ignoreCase = true)
        }
    }
}
