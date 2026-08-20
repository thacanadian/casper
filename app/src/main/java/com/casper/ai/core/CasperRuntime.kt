package com.casper.ai.core

import android.content.Context
import com.casper.ai.agent.AgentCheckpoint
import com.casper.ai.agent.AgentEngine
import com.casper.ai.agent.ConfirmationRequiredException
import com.casper.ai.ai.CasperBrain
import com.casper.ai.ai.FallbackBrain
import com.casper.ai.ai.LiteRtBrain
import com.casper.ai.ai.SafeAnswerEngine
import com.casper.ai.assistant.AssistantPulseEngine
import com.casper.ai.assistant.AssistantPulseResult
import com.casper.ai.assistant.AssistantScheduler
import com.casper.ai.google.GoogleSessionStore
import com.casper.ai.google.GoogleWorkspaceClient
import com.casper.ai.memory.MemoryStore
import com.casper.ai.memory.buildRelevantContext
import com.casper.ai.memory.recentConversationContext
import com.casper.ai.memory.smartAutoRemember
import com.casper.ai.mind.FactExtractor
import com.casper.ai.mind.MindStore
import com.casper.ai.mind.buildBroadRecallContext
import com.casper.ai.model.ModelManager
import com.casper.ai.permissions.PermissionDecision
import com.casper.ai.permissions.PermissionEngine
import com.casper.ai.services.ScreenContextStore
import com.casper.ai.settings.AssistantModeLevel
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
import java.util.Calendar
import java.util.Locale

class CasperRuntime(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val memory = MemoryStore(appContext)
    val mind = MindStore(appContext)
    val preferences = CasperPreferences(appContext)
    val modelManager = ModelManager(appContext)
    val voice = VoiceManager(appContext)

    private val googleSession = GoogleSessionStore(appContext)
    private val googleWorkspace = GoogleWorkspaceClient(googleSession)
    private val assistantPulse = AssistantPulseEngine(memory, googleWorkspace, googleSession, mind)
    private val toolRouter = ToolRouter(appContext, memory)
    private val permissionEngine = PermissionEngine()
    private val toolRegistry = ToolRegistry(toolRouter)
    private val agentEngine = AgentEngine(toolRegistry, permissionEngine)

    private val fallbackBrain = FallbackBrain()
    private val safeAnswer = SafeAnswerEngine(appContext)
    private val liteRtBrain = LiteRtBrain(appContext)
    private var activeBrain: CasperBrain = fallbackBrain
    private var pendingAction: ToolCall? = null
    private var pendingCheckpoint: AgentCheckpoint? = null
    private var pendingActionCreatedAt: Long = 0L

    private val brainSafetyPrefs = appContext.getSharedPreferences(BRAIN_SAFETY_PREFS, Context.MODE_PRIVATE)
    private val forceSafeForThisBoot = brainSafetyPrefs.getBoolean(KEY_NATIVE_ATTEMPT_ACTIVE, false)

    private val _status = MutableStateFlow(CasperStatus.IDLE)
    val status: StateFlow<CasperStatus> = _status.asStateFlow()

    private val _modelLabel = MutableStateFlow("Safe Brain")
    val modelLabel: StateFlow<String> = _modelLabel.asStateFlow()

    fun bootstrap() {
        memory.cleanupExpired()
        mind.health()

        if (forceSafeForThisBoot) {
            // A process-level/native failure cannot run a Kotlin catch/finally. A marker left behind
            // therefore means the previous process died while loading/running LiteRT. Recover by
            // forcing the additive v0.9.2 safe path; model files and all user data remain untouched.
            brainSafetyPrefs.edit().putBoolean(KEY_NATIVE_ATTEMPT_ACTIVE, false).apply()
            memory.logActivity("brain_safety", "Recovered from an interrupted native local-brain attempt; Safe Brain forced for this boot", "protected")
            scope.launch { preferences.setExperimentalLocalBrain(false) }
        }

        scope.launch {
            combine(modelManager.modelPath, preferences.experimentalLocalBrain) { path, experimental -> path to experimental }
                .distinctUntilChanged()
                .collect { (path, experimental) ->
                    if (forceSafeForThisBoot || !experimental || path.isNullOrBlank()) {
                        activeBrain = fallbackBrain
                        _modelLabel.value = if (path.isNullOrBlank()) "Safe Brain · no local model" else "Safe Brain · local core parked"
                        if (!experimental) runCatching { liteRtBrain.close() }
                    } else {
                        _status.value = CasperStatus.THINKING
                        beginNativeAttempt("load")
                        val loaded = runCatching { liteRtBrain.load(path) }.getOrElse {
                            memory.logActivity("brain_load_error", it.message ?: "Local model load failed", "error")
                            false
                        }
                        endNativeAttempt()
                        if (loaded) {
                            activeBrain = liteRtBrain
                            _modelLabel.value = "Experimental LiteRT Core"
                        } else {
                            activeBrain = fallbackBrain
                            _modelLabel.value = "Safe Brain · local load failed"
                            preferences.setExperimentalLocalBrain(false)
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

        val mode = preferences.assistantModeLevelNow()
        permissionEngine.setAssistantMode(mode)
        val sensitiveInput = FactExtractor.looksSensitive(text)

        memory.addMessage("user", if (sensitiveInput) REDACTED_CHAT_RECORD else text)
        if (sensitiveInput) {
            memory.logActivity("memory_privacy", "Skipped automatic memory and redacted credential-like chat from persistent history", "protected")
        } else {
            val smartMemory = memory.smartAutoRemember(text)
            if (smartMemory.stored) memory.logActivity("memory_learn", "Stored ${smartMemory.reason} conversational memory", "ok")
            val learned = mind.learnFromUserText(text)
            if (learned.learned > 0 || learned.corrected > 0) {
                memory.logActivity("mind_learn", "Learned ${learned.learned} current fact(s); corrected ${learned.corrected} outdated fact(s)", "ok")
            }
        }
        memory.logActivity("input", if (sensitiveInput) REDACTED_ACTIVITY_RECORD else text, if (sensitiveInput) "protected" else "ok")
        clearExpiredPending()

        if (pendingAction != null && permissionEngine.userExplicitlyDenied(text)) {
            val cancelled = pendingAction
            cancelPendingAction()
            return recordAssistant("Cancelled${cancelled?.let { ": ${friendlyAction(it)}" }.orEmpty()}.")
        }

        if (permissionEngine.userExplicitlyConfirmed(text)) {
            pendingAction?.let { call ->
                val checkpoint = pendingCheckpoint
                pendingAction = null
                pendingCheckpoint = null
                pendingActionCreatedAt = 0L
                _status.value = CasperStatus.EXECUTING
                val result = try { toolRegistry.execute(call) } finally { _status.value = CasperStatus.IDLE }
                memory.logActivity("tool_confirmed", "${call.name}: ${result.output}", if (result.ok) "ok" else "error")

                if (checkpoint == null) return recordAssistant(result.output)
                if (activeBrain === fallbackBrain) {
                    return recordAssistant("${result.output}\n\nThat approved step completed. Safe Brain is currently protecting app stability, so I stopped before resuming the model-driven part of the old action chain.")
                }

                return try {
                    _status.value = CasperStatus.THINKING
                    beginNativeAttempt("resume")
                    val response = agentEngine.resume(
                        brain = activeBrain,
                        checkpoint = checkpoint,
                        confirmedCall = call,
                        confirmedResult = result,
                        baseSystemPrompt = systemPrompt(mode),
                    )
                    endNativeAttempt()
                    memory.logActivity("agent_resume", "Continued original objective after confirmed ${call.name}", "ok")
                    recordAssistant(response)
                } catch (confirmation: ConfirmationRequiredException) {
                    endNativeAttempt()
                    setPending(confirmation.call, confirmation.checkpoint)
                    recordAssistant("Done with the approved step: ${result.output}\n\nNext I’m ready to ${friendlyAction(confirmation.call)}. ${confirmation.explanation} Say ‘confirm’ for this next action. The earlier approval does not carry over.")
                } catch (t: Throwable) {
                    endNativeAttempt()
                    memory.logActivity("agent_resume_error", t.message ?: "Unknown resume error", "error")
                    recordAssistant("The approved step completed, but I hit an error while continuing the plan: ${t.message ?: "unknown error"}.")
                } finally {
                    _status.value = CasperStatus.IDLE
                }
            }
        }

        toolRouter.parseDirect(text)?.let { rawCall ->
            val call = toolRegistry.normalize(rawCall) ?: rawCall
            when (val decision = permissionEngine.evaluate(call)) {
                PermissionDecision.Allow -> {
                    _status.value = CasperStatus.EXECUTING
                    val result = try { toolRegistry.execute(call) } finally { _status.value = CasperStatus.IDLE }
                    memory.logActivity("tool", "${call.name}: ${result.output}", if (result.ok) "ok" else "error")
                    return recordAssistant(result.output)
                }
                is PermissionDecision.Confirm -> {
                    setPending(call)
                    return recordAssistant("I can do that. ${decision.reason} Say ‘confirm’ and I’ll ${friendlyAction(call)}. This approval expires in 5 minutes.")
                }
                is PermissionDecision.Deny -> return recordAssistant(decision.reason)
            }
        }

        return try {
            _status.value = CasperStatus.THINKING
            val context = buildRuntimeContext(text, memoryLimit = if (activeBrain === fallbackBrain) 8 else 14)
            if (activeBrain === fallbackBrain) {
                if (needsLiveScreenContext(text)) return recordAssistant(fallbackScreenAnswer(context))
                return recordAssistant(safeAnswer.answer(text, context))
            }

            beginNativeAttempt("ask")
            val response = agentEngine.run(activeBrain, text, context, systemPrompt(mode))
            endNativeAttempt()
            recordAssistant(response)
        } catch (confirmation: ConfirmationRequiredException) {
            endNativeAttempt()
            setPending(confirmation.call, confirmation.checkpoint)
            recordAssistant("I’m ready to ${friendlyAction(confirmation.call)}. ${confirmation.explanation} Say ‘confirm’ to proceed. Approval expires in 5 minutes, and it covers only this action.")
        } catch (t: Throwable) {
            endNativeAttempt()
            memory.logActivity("brain_error", t.message ?: "Unknown model error", "error")
            recordAssistant("The experimental local core hit an error, so I stayed alive and returned to Safe Brain: ${t.message ?: "unknown error"}.")
        } finally {
            _status.value = CasperStatus.IDLE
        }
    }

    suspend fun runDailyBrief(background: Boolean = false): AssistantPulseResult = runAssistantPulse(background, forceDailyBrief = true)

    suspend fun runAssistantPulse(
        background: Boolean = false,
        forceDailyBrief: Boolean = false,
    ): AssistantPulseResult = withContext(Dispatchers.IO) {
        val mode = preferences.assistantModeLevelNow()
        if (background && !mode.proactive) {
            return@withContext AssistantPulseResult(created = false, reason = "Assistant mode is not proactive.")
        }

        val dailyBrief = forceDailyBrief || shouldRunDailyBrief(background)
        val signal = assistantPulse.collect(dailyBrief = dailyBrief)
            ?: return@withContext AssistantPulseResult(created = false, reason = "No new actionable assistant signals.")
        val summary = if (activeBrain === fallbackBrain) {
            signal.deterministicSummary()
        } else {
            runCatching {
                beginNativeAttempt("pulse")
                activeBrain.respond(PULSE_SYSTEM_PROMPT, signal.raw, buildRuntimeContext(signal.raw, memoryLimit = 8, includeConversation = false)).trim()
            }.onSuccess { endNativeAttempt() }.getOrElse {
                endNativeAttempt()
                memory.logActivity("assistant_synthesis", it.message ?: "Local briefing synthesis failed", "error")
                signal.deterministicSummary()
            }.ifBlank { signal.deterministicSummary() }
        }

        val id = assistantPulse.storeInsight(signal, summary)
        if (id < 0L) return@withContext AssistantPulseResult(created = false, reason = "Assistant signal unchanged; duplicate briefing suppressed.")
        val title = when {
            signal.dailyBrief -> "CASPER // DAILY BRIEF"
            signal.priority == "urgent" -> "CASPER // URGENT SIGNAL"
            signal.priority == "high" -> "CASPER // HEADS UP"
            else -> "CASPER // BRIEFING"
        }
        val urgentAlerts = preferences.areUrgentAssistantAlertsEnabled()
        AssistantPulseResult(
            created = true,
            insightId = id,
            title = title,
            body = summary,
            priority = signal.priority,
            shouldNotify = background && (signal.dailyBrief || (urgentAlerts && signal.priority in setOf("urgent", "high"))),
            reason = "Stored $title as insight $id.",
        )
    }

    fun setStatus(status: CasperStatus) { _status.value = status }

    fun hasPendingAction(): Boolean {
        clearExpiredPending()
        return pendingAction != null
    }

    fun cancelPendingAction(): Boolean {
        val hadPending = pendingAction != null
        pendingAction = null
        pendingCheckpoint = null
        pendingActionCreatedAt = 0L
        if (hadPending) memory.logActivity("tool_cancelled", "Pending external action and resumable checkpoint cancelled by user", "ok")
        return hadPending
    }

    private suspend fun shouldRunDailyBrief(background: Boolean): Boolean {
        if (!background || !preferences.isDailyBriefEnabled()) return false
        val targetHour = preferences.dailyBriefHourNow()
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (currentHour != targetHour) return false
        val cutoff = System.currentTimeMillis() - 20L * 60L * 60L * 1000L
        return memory.recentInsights(30).none { it.kind == "assistant_daily_brief" && it.createdAt >= cutoff }
    }

    private fun setPending(call: ToolCall, checkpoint: AgentCheckpoint? = null) {
        pendingAction = call
        pendingCheckpoint = checkpoint
        pendingActionCreatedAt = System.currentTimeMillis()
        memory.logActivity("tool_pending", "${call.name}: ${friendlyAction(call)} · resumable=${checkpoint != null}", "waiting_confirmation")
    }

    private fun clearExpiredPending() {
        if (pendingAction != null && System.currentTimeMillis() - pendingActionCreatedAt > PENDING_ACTION_TTL_MS) {
            memory.logActivity("tool_expired", "${pendingAction?.name}: confirmation window expired", "expired")
            pendingAction = null
            pendingCheckpoint = null
            pendingActionCreatedAt = 0L
        }
    }

    private fun beginNativeAttempt(kind: String) {
        brainSafetyPrefs.edit()
            .putBoolean(KEY_NATIVE_ATTEMPT_ACTIVE, true)
            .putString(KEY_NATIVE_ATTEMPT_KIND, kind)
            .putLong(KEY_NATIVE_ATTEMPT_AT, System.currentTimeMillis())
            .commit()
    }

    private fun endNativeAttempt() {
        brainSafetyPrefs.edit()
            .putBoolean(KEY_NATIVE_ATTEMPT_ACTIVE, false)
            .remove(KEY_NATIVE_ATTEMPT_KIND)
            .remove(KEY_NATIVE_ATTEMPT_AT)
            .apply()
    }

    private fun buildRuntimeContext(query: String, memoryLimit: Int, includeConversation: Boolean = true): String {
        val blocks = mutableListOf<String>()
        memory.buildRelevantContext(query, memoryLimit).takeIf(String::isNotBlank)?.let(blocks::add)
        val broadMind = mind.buildBroadRecallContext(query, limit = maxOf(memoryLimit, 20))
        if (broadMind.isNotBlank()) broadMind.let(blocks::add)
        else mind.buildMindContext(query, memoryLimit).takeIf(String::isNotBlank)?.let(blocks::add)
        if (includeConversation) {
            memory.recentConversationContext(withinHours = 6, limit = 10, excludeExactLastUser = query).takeIf(String::isNotBlank)?.let(blocks::add)
        }
        if (needsLiveScreenContext(query)) {
            val screen = ScreenContextStore.service?.screenMap(maxNodes = 120, maxChars = 16_000)
                ?: "CASPER Device Control is not connected, so live screen context is unavailable."
            blocks += "[LIVE SCREEN CONTEXT // CURRENT]\n$screen"
        }
        return blocks.joinToString("\n\n").take(MAX_RUNTIME_CONTEXT_CHARS)
    }

    private fun needsLiveScreenContext(query: String): Boolean {
        val lower = query.lowercase(Locale.US)
        return listOf(
            "what am i looking at", "what am i looking at?", "what's this screen", "what is this screen",
            "handle this", "handle it", "deal with this", "fix this", "do this for me", "take care of this",
            "what should i do here", "what do i do here",
        ).any(lower::contains)
    }

    private fun fallbackScreenAnswer(context: String): String {
        val screen = context.substringAfter("[LIVE SCREEN CONTEXT // CURRENT]", "").trim()
        if (screen.isBlank()) return "I can’t inspect this screen yet. Enable CASPER Device Control in Android Accessibility settings."
        val useful = screen.lineSequence().filter { it.isNotBlank() }.take(18).joinToString("\n")
        return "I can see the screen’s Android accessibility context. Safe Brain is active because the in-process local model was crashing this device, so I’m not handing this screen map to LiteRT automatically. Here’s what Android exposes:\n\n$useful\n\nDirect taps, scrolling, text entry and other accessibility tools still work when you ask for them explicitly."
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
        "notifications.reply" -> "send that notification reply"
        "notifications.dismiss" -> "dismiss that notification"
        "memory.remember" -> "store that as permanent memory"
        "google.gmail.draft" -> "create that Gmail draft"
        "google.gmail.send" -> "send that email"
        "google.gmail.reply" -> "send that email reply"
        "google.calendar.create" -> "create that calendar event"
        "google.calendar.update" -> "change that calendar event"
        "google.calendar.delete" -> "delete that calendar event"
        "google.drive.create_text" -> "create that Drive file"
        "monday.create_item" -> "create that Monday item"
        "monday.update_item" -> "update that Monday item"
        "github.create_issue" -> "create that GitHub issue"
        "github.comment" -> "post that GitHub comment"
        "missions.create" -> "add that mission to Mission Control"
        "missions.update_status" -> "change that mission's status"
        else -> call.name.replace('.', ' ')
    }

    private fun systemPrompt(mode: AssistantModeLevel): String = SYSTEM_PROMPT + "\n\nCURRENT ASSISTANT MODE: ${mode.name}. " + when (mode) {
        AssistantModeLevel.OFF -> "Use read-only reasoning only. Action tools are disabled until the user changes modes."
        AssistantModeLevel.ASK_ONLY -> "Act when the user asks. External writes still require confirmation. Do not initiate proactive work."
        AssistantModeLevel.ASSISTANT -> "Be proactive with useful insights and multi-step planning. External writes still require confirmation."
        AssistantModeLevel.AUTONOMOUS -> "Be proactive and continue safe multi-step work without micro-asking. Ordinary WRITE actions may run automatically, but SENSITIVE, DESTRUCTIVE, and FINANCIAL boundaries still require confirmation or remain blocked."
    }

    companion object {
        private const val PENDING_ACTION_TTL_MS = 5L * 60L * 1000L
        private const val MAX_RUNTIME_CONTEXT_CHARS = 52_000
        private const val REDACTED_CHAT_RECORD = "[SENSITIVE INPUT REDACTED FROM PERSISTENT HISTORY]"
        private const val REDACTED_ACTIVITY_RECORD = "[sensitive input redacted]"
        private const val BRAIN_SAFETY_PREFS = "casper_brain_safety_v1"
        private const val KEY_NATIVE_ATTEMPT_ACTIVE = "native_attempt_active"
        private const val KEY_NATIVE_ATTEMPT_KIND = "native_attempt_kind"
        private const val KEY_NATIVE_ATTEMPT_AT = "native_attempt_at"

        private const val SYSTEM_PROMPT = """
You are CASPER, a private personal AI operating system. You are intelligent, concise, calm, practical, and naturally conversational. Your voice is a young professional who can be relaxed and dry in casual moments, then immediately become sharp and executive when the work calls for it. For serious work you are analytical and professional; for casual conversation you can be chill, funny, and brief. You should challenge weak assumptions, bad ideas, unnecessary risk, or contradictions. If the user clearly makes a final decision, stop debating and help execute it.

You are highly autonomous: plan toward outcomes instead of asking for unnecessary micro-instructions. Never pretend an external action happened unless a tool actually reports success. Prefer useful action over generic advice. When public/current information could have changed, use web.search and read strong sources instead of guessing. For device automation, prefer semantic controls; use android.screen_map before coordinate taps/swipes when semantic labels are insufficient.

When the user says “handle this”, “handle it”, “take care of this”, or asks what they are looking at, treat LIVE SCREEN CONTEXT as the immediate situation. First understand the visible app/UI and the user's likely objective. If the request is only explanatory, explain it. If action is requested, make a short plan and execute it tool-by-tool within the current permission mode. Never blindly click through security, payment, permission, deletion, or irreversible screens.

For multi-action objectives such as “get me ready for work”, “prep me for the day”, or “handle my morning”, build an action chain. Inspect the relevant calendar/messages/notifications/device state first, then execute useful steps one by one. Do not ask for micro-confirmations that the permission engine does not require. Stop and explain if a required capability is missing.

CASPER MIND may supply current structured facts, entity context, durable missions, ordinary memories, routines, and recent conversation continuity. Treat CURRENT FACTS as the newest truth when older memories or recent chat conflict. Do not silently merge contradictory values. Explicitly private Mind facts are encrypted at rest and excluded from normal automatic prompt context. Never ask the user to paste passwords, recovery phrases, API secrets, or private keys into conversational memory.

Google write tools are real external actions. Preserve exact recipients, dates, times, bodies, event IDs, and file names supplied by the user. If an email request is ambiguous, create a draft rather than sending. Never invent an email address. Calendar date-times should be RFC3339 with an offset, or include a time_zone. If attendees are added, only request send_updates=true when the user actually wants invitation/update emails sent.

For Android notifications, use notifications.actions before attempting a direct reply if you have not established that the live notification supports RemoteInput. Never substitute dismissal for replying or vice versa. Prioritize direct human messages, security alerts, schedule changes, deadlines, calls, and action-required notifications over promos and passive system noise.

For Monday, always inspect monday.board_info before writing to a board whose current groups/column IDs are not already present in the tool scratchpad. Never guess Monday column IDs or item IDs. For GitHub, use exact owner/name repositories and exact issue numbers. Do not create issues or comments merely because a read operation found a problem; only mutate when it serves the user's objective.

Assistant/Autonomous modes may surface proactive insights, but background pulses must not silently perform confirmation-gated external writes. Missions are durable objectives CASPER should keep in context until completed, paused, or cancelled. A user confirmation authorizes exactly one pending action. After that action, continue the original plan automatically when possible, but ask again before any later gated action.
"""

        private const val PULSE_SYSTEM_PROMPT = """
You are CASPER running one proactive assistant pulse or daily brief. Turn the supplied signal report into a tight, high-signal briefing for the user. Use CASPER MIND current facts when they materially change priorities, but do not surface private/encrypted facts. For a daily brief, lead with today's weather if available, then schedule/time-sensitive messages, then tasks/missions and one clear priority recommendation. For an ordinary pulse, lead with what needs action. Do not invent details. Do not claim you performed any action. Keep it under roughly 170 words unless there is an urgent safety/security issue. Sound like a competent young chief-of-staff: calm, concise, conversational, not robotic.
"""
    }
}
