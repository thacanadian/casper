package com.casper.ai.permissions

import com.casper.ai.tools.ToolCall
import java.util.Locale

class PermissionEngine {
    fun evaluate(call: ToolCall, explicitlyConfirmed: Boolean = false): PermissionDecision {
        // Financial writes are a build-level hard stop, not a confirmable preference.
        if (call.risk == ActionRisk.FINANCIAL) {
            return PermissionDecision.Deny("Financial write actions are disabled in this build. Read-only finance can be added later.")
        }
        if (explicitlyConfirmed) return PermissionDecision.Allow
        return when (call.risk) {
            ActionRisk.READ_ONLY, ActionRisk.LOW -> PermissionDecision.Allow
            ActionRisk.WRITE -> PermissionDecision.Confirm("This changes something outside CASPER.")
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
        ) || value.startsWith("confirm ") || value.startsWith("go ahead and ")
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
