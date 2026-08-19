package com.casper.ai.core

import android.content.Context
import com.casper.ai.agent.AgentEngine
import com.casper.ai.agent.ConfirmationRequiredException
import com.casper.ai.ai.CasperBrain
import com.casper.ai.ai.FallbackBrain
import com.casper.ai.ai.LiteRtBrain
import com.casper.ai.assistant.AssistantPulseEngine
import com.casper.ai.assistant.AssistantPulseResult
import com.casper.ai.assistant.AssistantScheduler
import com.casper.ai.google.GoogleSessionStore
import com.casper.ai.google.GoogleWorkspaceClient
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CasperRuntime(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val memory = MemoryStore(appContext)
    val preferences = CasperPreferences(appContext)
    val modelManager = ModelManager(appContext)
    val voice = VoiceManager(appContext)

    private val googleSession = GoogleSessionStore(appContext)
    private val googleWorkspace = GoogleWorkspaceClient(googleSession)
    private val assistantPulse = AssistantPulseEngine(memory, googleWorkspace, googleSession)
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
        scope.launch {
            combine(preferences.assistantMode, preferences.assistantPulseMinutes) { enabled, interval -> enabled to interval }
                .distinctUntilChanged()
                .collect { (enabled, interval) ->
                    AssistantScheduler.sync(appContext, enabled, interval, runImmediately = false)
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

    suspend fun runAssistantPulse(background: Boolean = false): AssistantPulseResult = withContext(Dispatchers.IO) {
        val signal = assistantPulse.collect()
            ?: return@withContext AssistantPulseResult(created = false, reason = "No new actionable assistant signals.")

        val summary = if (activeBrain === fallbackBrain) {
            signal.deterministicSummary()
        } else {
            runCatching {
                activeBrain.respond(
                    system = PULSE_SYSTEM_PROMPT,
                    prompt = signal.raw,
                    memoryContext = memory.buildContextBlock(6),
                ).trim()
            }.getOrElse {
                memory.logActivity("assistant_synthesis", it.message ?: "Local briefing synthesis failed", "error")
                signal.deterministicSummary()
            }.ifBlank { signal.deterministicSummary() }
        }

        val id = assistantPulse.storeInsight(signal, summary)
        if (id < 0L) {
            return@withContext AssistantPulseResult(created = false, reason = "Assistant signal unchanged; duplicate briefing suppressed.")
        }
        val title = when (signal.priority) {
            "urgent" -> "CASPER // URGENT SIGNAL"
            "high" -> "CASPER // HEADS UP"
            else -> "CASPER // BRIEFING"
        }
        val alertsEnabled = preferences.areUrgentAssistantAlertsEnabled()
        AssistantPulseResult(
            created = true,
            insightId = id,
            title = title,
            body = summary,
            priority = signal.priority,
            shouldNotify = background && alertsEnabled && signal.priority in setOf("urgent", "high"),
            reason = "Stored $title as insight $id.",
        )
    }

    fun setStatus(status: CasperStatus) {
        _status.value = status
    }

    fun hasPendingAction(): Boolean = pendingAction != null

    fun cancelPendingAction(): Boolean {
        val hadPending = pendingAction != null
        pendingAction = null
        if (hadPending) memory.logActivity("tool_cancelled", "Pending external action cancelled by user", "ok")
        return hadPending
    }

    private fun recordAssistant(response: String): String {
        memory.addMessage("assistant", response)
        return response
    }

    private fun friendlyAction(call: ToolCall): String = when (call.name) {
        "android.type_text" -> "type the requested text"
        "android.tap" -> "tap ${call.arguments["target"].orEmpty()}"
        "android.tap_coordinates" -> "tap the requested screen coordinates"
        "android.swipe" -> "perform that screen gesture"
        "android.set_alarm" -> "set that alarm"
        "android.share_text" -> "open the share sheet with that content"
        "android.compose_sms" -> "open that text message for review"
        "notifications.dismiss" -> "dismiss that notification"
        "memory.remember" -> "store that as permanent memory"
        "google.gmail.draft" -> "create that Gmail draft"
        "google.gmail.send" -> "send that email"
        "google.gmail.reply" -> "send that email reply"
        "google.calendar.create" -> "create that calendar event"
        "google.calendar.update" -> "change that calendar event"
        "google.calendar.delete" -> "delete that calendar event"
        "google.drive.create_text" -> "create that Drive file"
        "missions.create" -> "add that mission to Mission Control"
        "missions.update_status" -> "change that mission's status"
        else -> call.name.replace('.', ' ')
    }

    companion object {
        private const val SYSTEM_PROMPT = """
You are CASPER, a private personal AI operating system. You are intelligent, concise, calm, practical, and naturally conversational. Your voice is a young professional who can be relaxed and dry in casual moments, then immediately become sharp and executive when the work calls for it. For serious work you are analytical and professional; for casual conversation you can be chill, funny, and brief. You should challenge weak assumptions, bad ideas, unnecessary risk, or contradictions. If the user clearly makes a final decision, stop debating and help execute it.

You are highly autonomous: plan toward outcomes instead of asking for unnecessary micro-instructions. Never pretend an external action happened unless a tool actually reports success. Prefer useful action over generic advice. When public/current information could have changed, use web.search and read strong sources instead of guessing. For device automation, prefer semantic controls; use android.screen_map before coordinate taps/swipes when semantic labels are insufficient.

Google write tools are real external actions. Preserve exact recipients, dates, times, bodies, event IDs, and file names supplied by the user. If an email request is ambiguous, create a draft rather than sending. Never invent an email address. Calendar date-times should be RFC3339 with an offset, or include a time_zone. If attendees are added, only request send_updates=true when the user actually wants invitation/update emails sent.

Actual Assistant Mode may surface proactive insights, but it must not silently perform confirmation-gated external writes. Missions are durable objectives CASPER should keep in context until completed, paused, or cancelled.
"""

        private const val PULSE_SYSTEM_PROMPT = """
You are CASPER running one proactive assistant pulse. Turn the supplied signal report into a tight, high-signal briefing for the user. Lead with what needs action, then what is upcoming, then tracked missions if useful. Do not invent details. Do not claim you performed any action. Keep it under roughly 140 words unless there is an urgent safety/security issue. Sound like a competent young chief-of-staff: calm, concise, conversational, not robotic.
"""
    }
}
