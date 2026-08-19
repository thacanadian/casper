package com.casper.ai.agent

import com.casper.ai.ai.CasperBrain
import com.casper.ai.permissions.PermissionDecision
import com.casper.ai.permissions.PermissionEngine
import com.casper.ai.tools.ToolRegistry

class AgentEngine(
    private val registry: ToolRegistry,
    private val permissions: PermissionEngine
) {
    suspend fun run(
        brain: CasperBrain,
        userRequest: String,
        memoryContext: String,
        baseSystemPrompt: String
    ): String {
        var scratch = "User objective: $userRequest"

        repeat(MAX_STEPS) { step ->
            val response = brain.respond(
                system = buildSystem(baseSystemPrompt),
                prompt = scratch,
                memoryContext = memoryContext
            )
            when (val directive = AgentDirective.parse(response)) {
                is AgentDirective.Final -> return directive.message
                is AgentDirective.UseTool -> {
                    val normalized = registry.normalize(directive.call)
                        ?: return "I tried to use an unavailable capability: ${directive.call.name}."
                    when (val decision = permissions.evaluate(normalized)) {
                        PermissionDecision.Allow -> {
                            val result = registry.execute(normalized)
                            scratch += "\n\nStep ${step + 1} tool result\nTool: ${normalized.name}\nSuccess: ${result.ok}\nOutput: ${result.output}\nContinue toward the original objective."
                        }
                        is PermissionDecision.Confirm -> throw ConfirmationRequiredException(normalized, decision.reason)
                        is PermissionDecision.Deny -> return decision.reason
                    }
                }
            }
        }
        return "I hit my current ${MAX_STEPS}-step autonomy limit before finishing. I stopped rather than loop indefinitely."
    }

    private fun buildSystem(base: String): String = """
$base

You can execute CASPER tools. Decide whether the request needs a tool. Return exactly ONE JSON object and no markdown.
If the objective is complete or no tool is needed:
{"kind":"final","message":"your response"}
If a tool is needed:
{"kind":"tool","tool":"tool.name","arguments":{"key":"value"},"reason":"brief reason"}

Available tools:
${registry.catalog()}

Never claim a tool succeeded before receiving its tool result. Prefer the smallest useful action. Continue multi-step objectives one tool at a time.
""".trim()

    companion object {
        private const val MAX_STEPS = 8
    }
}
