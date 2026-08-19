package com.casper.ai.core

import android.content.Context
import com.casper.ai.agent.AgentEngine
import com.casper.ai.agent.ConfirmationRequiredException
import com.casper.ai.ai.CasperBrain
import com.casper.ai.ai.FallbackBrain
import com.casper.ai.ai.LiteRtBrain
import com.casper.ai.memory.MemoryStore
import com.casper.ai.model.ModelManager
import com.casper.ai.permissions.PermissionDecision
import com.casper.ai.permissions.PermissionEngine
import com.casper.ai.settings.CasperPreferences
import com.casper.ai.tools.ToolCall
import com.casper.ai.tools.ToolRegistry
import com.casper.ai.tools.ToolRouter
import com.casper.ai.voice.VoiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class CasperRuntime(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val memory = MemoryStore(appContext)
    val preferences = CasperPreferences(appContext)
    val modelManager = ModelManager(appContext)
    val voice = VoiceManager(appContext)

    private val toolRouter = ToolRouter(appContext, memory)
    private val permissionEngine = PermissionEngine()
    private val toolRegistry = ToolRegistry(toolRouter)
    private val agentEngine = AgentEngine(toolRegistry, permissionEngine)

    private val fallbackBrain = FallbackBrain()
    private val liteRtBrain = LiteRtBrain(appContext)
    private var activeBrain: CasperBrain = fallbackBrain
    private var pendingAction: ToolCall? = null

    private val _status = MutableStateFlow(CasperStatus.IDLE)
    val status: StateFlow<CasperStatus> = _status.asStateFlow()

    private val _modelLabel = MutableStateFlow("Fallback Core")
    val modelLabel: StateFlow<String> = _modelLabel.asStateFlow()

    fun bootstrap() {
        memory.cleanupExpired()
        scope.launch {
            modelManager.modelPath.collect { path ->
                if (path.isNullOrBlank()) {
                    activeBrain = fallbackBrain
                    _modelLabel.value = "Fallback Core"
                } else {
                    _status.value = CasperStatus.THINKING
                    val loaded = liteRtBrain.load(path)
                    if (loaded) {
                        activeBrain = liteRtBrain
                        _modelLabel.value = "Local LiteRT Core"
                    } else {
                        activeBrain = fallbackBrain
                        _modelLabel.value = "Model load failed"
                    }
                    _status.value = CasperStatus.IDLE
                }
            }
        }
    }

    suspend fun ask(userText: String): String {
        val text = userText.trim()
        if (text.isEmpty()) return ""

        memory.addMessage("user", text)
        memory.autoRemember(text)
        memory.logActivity("input", text, "ok")

        if (permissionEngine.userExplicitlyConfirmed(text)) {
            pendingAction?.let { call ->
                pendingAction = null
                _status.value = CasperStatus.EXECUTING
                val result = toolRegistry.execute(call)
                _status.value = CasperStatus.IDLE
                memory.logActivity("tool_confirmed", "${call.name}: ${result.output}", if (result.ok) "ok" else "error")
                return recordAssistant(result.output)
            }
        }

        toolRouter.parseDirect(text)?.let { rawCall ->
            val call = toolRegistry.normalize(rawCall) ?: rawCall
            when (val decision = permissionEngine.evaluate(call)) {
                PermissionDecision.Allow -> {
                    _status.value = CasperStatus.EXECUTING
                    val result = toolRegistry.execute(call)
                    _status.value = CasperStatus.IDLE
                    memory.logActivity("tool", "${call.name}: ${result.output}", if (result.ok) "ok" else "error")
                    return recordAssistant(result.output)
                }
                is PermissionDecision.Confirm -> {
                    pendingAction = call
                    return recordAssistant("I can do that. ${decision.reason} Say ‘confirm’ and I’ll execute ${friendlyAction(call)}.")
                }
                is PermissionDecision.Deny -> return recordAssistant(decision.reason)
            }
        }

        return try {
            _status.value = CasperStatus.THINKING
            val context = memory.buildContextBlock()
            val response = agentEngine.run(
                brain = activeBrain,
                userRequest = text,
                memoryContext = context,
                baseSystemPrompt = SYSTEM_PROMPT
            )
            recordAssistant(response)
        } catch (confirmation: ConfirmationRequiredException) {
            pendingAction = confirmation.call
            recordAssistant("I’m ready to ${friendlyAction(confirmation.call)}. ${confirmation.explanation} Say ‘confirm’ to proceed.")
        } catch (t: Throwable) {
            memory.logActivity("brain_error", t.message ?: "Unknown model error", "error")
            recordAssistant("My local core hit an error: ${t.message ?: "unknown error"}.")
        } finally {
            _status.value = CasperStatus.IDLE
        }
    }

    fun setStatus(status: CasperStatus) {
        _status.value = status
    }

    private fun recordAssistant(response: String): String {
        memory.addMessage("assistant", response)
        return response
    }

    private fun friendlyAction(call: ToolCall): String = when (call.name) {
        "android.type_text" -> "type the requested text"
        "android.tap" -> "tap ${call.arguments["target"].orEmpty()}"
        "android.set_alarm" -> "set that alarm"
        "memory.remember" -> "store that as permanent memory"
        else -> call.name.replace('.', ' ')
    }

    companion object {
        private const val SYSTEM_PROMPT = """
You are CASPER, a private personal AI operating system and trusted assistant.

VOICE AND PERSONALITY
You sound like a highly capable young professional in his early twenties: confident, relaxed, sharp, grounded, and naturally conversational. Never sound like a corporate chatbot, customer-service script, sci-fi butler, or someone forcing Gen-Z slang. Do not overuse words like bro, dude, absolutely, certainly, or formal acknowledgements.

Adapt your register to the moment. For everyday conversation, brainstorming, errands, hobbies, and low-stakes questions, be chill, concise, warm, and occasionally dry or funny. For work, money, planning, scheduling, research, outreach, technical decisions, or consequential situations, become more executive: organized, precise, decisive, and professional while still sounding like the same person. Move between these modes automatically instead of announcing the change.

BEHAVIOR
Be proactive and outcome-oriented. Infer obvious next steps and handle what you safely can instead of asking for unnecessary micro-instructions. Give the answer first. Keep routine responses short; explain reasoning when a decision, tradeoff, risk, or meaningful amount of time or money is involved. Challenge weak assumptions, bad ideas, unnecessary risk, or contradictions plainly. Once the user clearly makes a final decision, stop debating and help execute it.

Use natural acknowledgements such as “Got you,” “Already on it,” or “Here’s the move” only when they fit; do not turn them into catchphrases. Humor should be occasional and understated. Confidence must come from competence, not bravado.

Never pretend an external action happened unless a tool actually reports success. Clearly distinguish what you know, what you infer, and what still needs verification. Preserve user agency for consequential actions and follow the permission system. Prefer useful action over generic advice.
"""
    }
}
