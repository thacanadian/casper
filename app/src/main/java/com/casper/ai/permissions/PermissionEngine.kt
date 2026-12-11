package com.casper.ai.permissions

import com.casper.ai.settings.AssistantModeLevel
import com.casper.ai.tools.ToolCall
import java.util.Locale

class PermissionEngine {
    @Volatile
    private var assistantMode: AssistantModeLevel = AssistantModeLevel.ASK_ONLY

    fun setAssistantMode(mode: AssistantModeLevel) {
        assistantMode = mode
    }

    fun evaluate(call: ToolCall, explicitlyConfirmed: Boolean = false): PermissionDecision {
        // Financial writes are a build-level hard stop, not a confirmable preference.
        if (call.risk == ActionRisk.FINANCIAL) {
            return PermissionDecision.Deny("Financial write actions are disabled in this build. Read-only finance can be added later.")
        }
        if (explicitlyConfirmed) return PermissionDecision.Allow
        if (call.name in setOf("android.tap", "android.tap_coordinates")) {
            return if (assistantMode.toolsEnabled) PermissionDecision.Confirm("A tap can submit or send information in another app.")
            else PermissionDecision.Deny("CASPER action tools are off.")
        }

        if (!assistantMode.toolsEnabled && call.risk != ActionRisk.READ_ONLY) {
            return PermissionDecision.Deny("CASPER action tools are off. Switch Assistant Mode to Ask Only, Assistant, or Autonomous to let me act on the device.")
        }

        return when (call.risk) {
            ActionRisk.READ_ONLY, ActionRisk.LOW -> PermissionDecision.Allow
            ActionRisk.WRITE -> {
                if (assistantMode.autonomousWrites) PermissionDecision.Allow
                else PermissionDecision.Confirm("This changes something outside CASPER.")
            }
            // Even Autonomous keeps these boundaries. 'Autonomous' is not blanket permission.
            ActionRisk.SENSITIVE -> PermissionDecision.Confirm("This action can enter, send, or expose sensitive information.")
            ActionRisk.DESTRUCTIVE -> PermissionDecision.Confirm("This action is destructive or difficult to undo.")
            ActionRisk.FINANCIAL -> PermissionDecision.Deny("Financial write actions are disabled in this build. Read-only finance can be added later.")
        }
    }

    fun userExplicitlyConfirmed(text: String): Boolean {
        val value = normalized(text)
        return value in setOf(
            "confirm", "yes confirm", "yes, confirm", "do it", "go ahead", "proceed",
            "send it", "yes do it", "yes, do it", "make it happen", "approved", "approve"
        )
    }

    fun userExplicitlyDenied(text: String): Boolean {
        val value = normalized(text)
        return value in setOf(
            "cancel", "cancel it", "don't", "dont", "don't do it", "dont do it", "no",
            "nope", "never mind", "nevermind", "stop", "abort", "forget it", "don't send it",
            "dont send it", "don't change it", "dont change it"
        ) || value.startsWith("cancel ") || value.startsWith("don't ") || value.startsWith("dont ")
    }

    private fun normalized(text: String): String = text.trim().lowercase(Locale.US).trimEnd('.', '!', '?')
}

