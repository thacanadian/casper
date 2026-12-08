package com.casper.ai.permissions

import com.casper.ai.settings.AssistantModeLevel
import com.casper.ai.tools.ToolCall
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionEngineTest {
    private val engine = PermissionEngine()

    @Test
    fun readOnlyAndLowRiskAreAutomaticInAskOnly() {
        engine.setAssistantMode(AssistantModeLevel.ASK_ONLY)
        assertTrue(engine.evaluate(ToolCall("read", risk = ActionRisk.READ_ONLY)) is PermissionDecision.Allow)
        assertTrue(engine.evaluate(ToolCall("open", risk = ActionRisk.LOW)) is PermissionDecision.Allow)
    }

    @Test
    fun writesSensitiveAndDestructiveNeedConfirmationInAssistant() {
        engine.setAssistantMode(AssistantModeLevel.ASSISTANT)
        assertTrue(engine.evaluate(ToolCall("write", risk = ActionRisk.WRITE)) is PermissionDecision.Confirm)
        assertTrue(engine.evaluate(ToolCall("send", risk = ActionRisk.SENSITIVE)) is PermissionDecision.Confirm)
        assertTrue(engine.evaluate(ToolCall("delete", risk = ActionRisk.DESTRUCTIVE)) is PermissionDecision.Confirm)
    }

    @Test
    fun autonomousAllowsOrdinaryWriteButKeepsHardBoundaries() {
        engine.setAssistantMode(AssistantModeLevel.AUTONOMOUS)
        assertTrue(engine.evaluate(ToolCall("write", risk = ActionRisk.WRITE)) is PermissionDecision.Allow)
        assertTrue(engine.evaluate(ToolCall("send", risk = ActionRisk.SENSITIVE)) is PermissionDecision.Confirm)
        assertTrue(engine.evaluate(ToolCall("delete", risk = ActionRisk.DESTRUCTIVE)) is PermissionDecision.Confirm)
        assertTrue(engine.evaluate(ToolCall("money", risk = ActionRisk.FINANCIAL)) is PermissionDecision.Deny)
    }

    @Test
    fun offKeepsReadOnlyReasoningButBlocksActionTools() {
        engine.setAssistantMode(AssistantModeLevel.OFF)
        assertTrue(engine.evaluate(ToolCall("read", risk = ActionRisk.READ_ONLY)) is PermissionDecision.Allow)
        assertTrue(engine.evaluate(ToolCall("open", risk = ActionRisk.LOW)) is PermissionDecision.Deny)
        assertTrue(engine.evaluate(ToolCall("write", risk = ActionRisk.WRITE)) is PermissionDecision.Deny)
    }

    @Test
    fun financialWritesStayDeniedEvenAfterConfirmation() {
        engine.setAssistantMode(AssistantModeLevel.AUTONOMOUS)
        assertTrue(engine.evaluate(ToolCall("money", risk = ActionRisk.FINANCIAL)) is PermissionDecision.Deny)
        assertTrue(engine.evaluate(ToolCall("money", risk = ActionRisk.FINANCIAL), explicitlyConfirmed = true) is PermissionDecision.Deny)
    }

    @Test
    fun naturalConfirmLanguageIsRecognized() {
        listOf("confirm", "Go ahead", "send it", "yes, do it", "approved").forEach {
            assertTrue("Expected confirmation: $it", engine.userExplicitlyConfirmed(it))
        }
        listOf("maybe", "looks good", "tell me more", "okay").forEach {
            assertFalse("Should not count as explicit confirmation: $it", engine.userExplicitlyConfirmed(it))
        }
    }

    @Test
    fun ambiguousConfirmationAndScreenTapsStayGated() {
        engine.setAssistantMode(AssistantModeLevel.AUTONOMOUS)
        assertTrue(engine.evaluate(ToolCall("android.tap", risk = ActionRisk.WRITE)) is PermissionDecision.Confirm)
        assertFalse(engine.userExplicitlyConfirmed("confirm nothing yet"))
        assertFalse(engine.userExplicitlyConfirmed("go ahead and explain first"))
    }

    @Test
    fun cancellationLanguageIsRecognized() {
        listOf("cancel", "no", "never mind", "don't do it", "abort", "don't send it").forEach {
            assertTrue("Expected cancellation: $it", engine.userExplicitlyDenied(it))
        }
        listOf("confirm", "continue", "why", "show me").forEach {
            assertFalse("Should not count as cancellation: $it", engine.userExplicitlyDenied(it))
        }
    }
}

