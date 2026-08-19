package com.casper.ai.permissions

import com.casper.ai.tools.ToolCall

class PermissionEngine {
    fun evaluate(call: ToolCall, explicitlyConfirmed: Boolean = false): PermissionDecision {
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
        val value = text.trim().lowercase()
        return value in setOf("confirm", "yes confirm", "do it", "go ahead", "proceed", "send it", "yes, do it") ||
            value.startsWith("confirm ") || value.startsWith("go ahead and ")
    }
}
