package com.casper.ai.core

import android.content.Context
import com.casper.ai.agent.AgentCheckpoint
import com.casper.ai.agent.AgentEngine
import com.casper.ai.agent.ConfirmationRequiredException
import com.casper.ai.ai.CasperBrain
import com.casper.ai.ai.FallbackBrain
import com.casper.ai.ai.LiteRtBrain
import com.casper.ai.ai.OpenAiCloudBrain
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
import com.casper.ai.tools.StopwatchStore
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
import kotlinx.coroutines.flow.first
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
    private val toolRegistry = ToolRegistry(toolRouter, appContext)
    private val agentEngine = AgentEngine(toolRegistry, permissionEngine)

    private val fallbackBrain = FallbackBrain()
    private val safeAnswer = SafeAnswerEngine(appContext)
    private val cloudBrain = OpenAiCloudBrain(appContext)
    private val liteRtBrain = LiteRtBrain(appContext)
    private val stopwatch = StopwatchStore(appContext)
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
                        _modelLabel.value = when {
                            cloudBrain.isConfigured() -> "Cloud Brain · ${cloudBrain.config.model}"
                            path.isNullOrBlank() -> "Safe Brain · no local model"
                            else -> "Safe Brain · local core parked"
                        }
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
                            _modelLabel.value = if (cloudBrain.isConfigured()) "Cloud Brain · ${cloudBrain.config.model}" else "Safe Brain · local load failed"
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

    fun cloudBrainConfigured(): Boolean = cloudBrain.isConfigured()
    fun cloudBrainModel(): String = cloudBrain.config.model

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

        val brain = selectBrain()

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
                if (brain === fallbackBrain) {
                    return recordAssistant("${result.output}\n\nThat approved step completed. Safe Brain is active, so I stopped before resuming the model-driven part of the old action chain.")
                }

                return try {
                    _status.value = CasperStatus.THINKING
                    if (brain === liteRtBrain) beginNativeAttempt("resume")
                    val response = agentEngine.resume(
                        brain = brain,
                        checkpoint = checkpoint,
                        confirmedCall = call,
                        confirmedResult = result,
                        baseSystemPrompt = systemPrompt(mode),
                    )
                    if (brain === liteRtBrain) endNativeAttempt()
                    memory.logActivity("agent_resume", "Continued original objective after confirmed ${call.name}", "ok")
                    recordAssistant(response)
                } catch (confirmation: ConfirmationRequiredException) {
                    if (brain === liteRtBrain) endNativeAttempt()
                    setPending(confirmation.call, confirmation.checkpoint)
                    recordAssistant("Done with the approved step: ${result.output}\n\nNext I’m ready to ${friendlyAction(confirmation.call)}. ${confirmation.explanation} Say ‘confirm’ for this next action. The earlier approval does not carry over.")
                } catch (t: Throwable) {
                    if (brain === liteRtBrain) endNativeAttempt()
                    memory.logActivity("agent_resume_error", t.message ?: "Unknown resume error", "error")
                    recordAssistant("The approved step completed, but I hit an error while continuing the plan: ${t.message ?: "unknown error"}.")
                } finally {
                    _status.value = CasperStatus.IDLE
                }
            }
        }

        applyPersonalityCommand(text)?.let { return recordAssistant(it) }

        // Cloud/experimental brains see the request first so actions can be wrapped in natural
        // conversation. Safe Brain retains the deterministic direct-command path as a fallback.
        if (brain === fallbackBrain) {
            parseClockDirect(text)?.let { rawCall ->
                val call = toolRegistry.normalize(rawCall) ?: rawCall
                val result = toolRegistry.execute(call)
                memory.logActivity("tool", "${call.name}: ${result.output}", if (result.ok) "ok" else "error")
                return recordAssistant(result.output)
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
        }

        return try {
            _status.value = CasperStatus.THINKING
            val context = buildRuntimeContext(text, memoryLimit = if (brain === fallbackBrain) 8 else 16)
            if (brain === fallbackBrain) {
                if (needsLiveScreenContext(text)) return recordAssistant(fallbackScreenAnswer(context))
                return recordAssistant(safeAnswer.answer(text, context))
            }

            if (brain === liteRtBrain) beginNativeAttempt("ask")
            val response = agentEngine.run(brain, text, context, systemPrompt(mode))
            if (brain === liteRtBrain) endNativeAttempt()
            recordAssistant(response)
        } catch (confirmation: ConfirmationRequiredException) {
            if (brain === liteRtBrain) endNativeAttempt()
            setPending(confirmation.call, confirmation.checkpoint)
            recordAssistant("I’m ready to ${friendlyAction(confirmation.call)}. ${confirmation.explanation} Say ‘confirm’ to proceed. Approval expires in 5 minutes, and it covers only this action.")
        } catch (t: Throwable) {
            if (brain === liteRtBrain) endNativeAttempt()
            val source = if (brain === cloudBrain) "cloud_brain_error" else "brain_error"
            memory.logActivity(source, t.message ?: "Unknown model error", "error")
            if (brain === cloudBrain) {
                val context = buildRuntimeContext(text, memoryLimit = 8)
                recordAssistant(safeAnswer.answer(text, context))
            } else {
                recordAssistant("The experimental local core hit an error, so I stayed alive and returned to Safe Brain: ${t.message ?: "unknown error"}.")
            }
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
        val brain = selectBrain()
        val summary = if (brain === fallbackBrain) {
            signal.deterministicSummary()
        } else {
            runCatching {
                if (brain === liteRtBrain) beginNativeAttempt("pulse")
                brain.respond(PULSE_SYSTEM_PROMPT, signal.raw, buildRuntimeContext(signal.raw, memoryLimit = 8, includeConversation = false)).trim()
            }.onSuccess { if (brain === liteRtBrain) endNativeAttempt() }.getOrElse {
                if (brain === liteRtBrain) endNativeAttempt()
                memory.logActivity("assistant_synthesis", it.message ?: "Briefing synthesis failed", "error")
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

    private fun selectBrain(): CasperBrain {
        if (activeBrain === liteRtBrain) {
            _modelLabel.value = "Experimental LiteRT Core"
            return liteRtBrain
        }
        if (cloudBrain.isConfigured()) {
            _modelLabel.value = "Cloud Brain · ${cloudBrain.config.model}"
            return cloudBrain
        }
        _modelLabel.value = if (modelManager.modelPath.value.isNullOrBlank()) "Safe Brain · no local model" else "Safe Brain · local core parked"
        return fallbackBrain
    }

    private fun parseClockDirect(text: String): ToolCall? {
        val lower = text.lowercase(Locale.US).trim().trimEnd('.', '!', '?')
        if ((lower.contains("time me") || lower.contains("start a stopwatch") || lower.contains("get a stopwatch ready")) && !lower.contains("start now")) {
            val label = if (lower.contains("run")) "run" else ""
            return ToolCall("android.stopwatch.prepare", mapOf("label" to label))
        }
        if (lower in setOf("start", "start it", "go", "go now") && stopwatch.isPrepared()) return ToolCall("android.stopwatch.start")
        if (lower in setOf("stop", "stop it", "done", "finish") && stopwatch.isRunning()) return ToolCall("android.stopwatch.stop")
        if (lower.contains("stopwatch status") || lower == "how long") return ToolCall("android.stopwatch.status")
        if (lower.contains("reset stopwatch")) return ToolCall("android.stopwatch.reset")
        if (lower.startsWith("set a timer for ") || lower.startsWith("set timer for ")) {
            val duration = text.substringAfter("timer for ", "").trim()
            return ToolCall("android.set_timer", mapOf("duration" to duration))
        }
        if (lower == "show timers" || lower == "show my timers") return ToolCall("android.show_timers")
        if (lower == "open clock" || lower == "open the clock") return ToolCall("android.open_clock")
        return null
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
            memory.recentConversationContext(withinHours = 6, limit = 14, excludeExactLastUser = query).takeIf(String::isNotBlank)?.let(blocks::add)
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
        return "I can see the screen’s Android accessibility context. Safe Brain is active, so I’m not handing this screen map to the unstable local model automatically. Here’s what Android exposes:\n\n$useful\n\nDirect taps, scrolling, text entry and other accessibility tools still work when you ask for them explicitly."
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

    private suspend fun applyPersonalityCommand(text: String): String? {
        val lower = text.lowercase(Locale.US).trim().removePrefix("casper").trimStart(',', ':', ' ')
        val percent = Regex("(?:set|reduce|increase|raise|lower|make)\\s+(humor|directness|direct|warmth|verbosity|length|challenge|slang)(?:\\s+setting)?\\s+(?:to|at)\\s+(\\d{1,3})%?").find(lower)
        if (percent != null) {
            val value = percent.groupValues[2].toInt().coerceIn(0, 100)
            when (percent.groupValues[1]) {
                "humor" -> preferences.setHumor(value)
                "directness", "direct" -> preferences.setDirectness(value)
                "warmth" -> preferences.setWarmth(value)
                "verbosity", "length" -> preferences.setVerbosity(value)
                "challenge" -> preferences.setChallenge(value)
                "slang" -> preferences.setSlang(value)
            }
            return "Updated ${percent.groupValues[1]} to $value%."
        }
        when {
            lower.contains("switch to the blue theme") || lower.contains("use the blue theme") -> { preferences.setAppearanceTheme("blue"); return "Switched to the blue theme." }
            lower.contains("switch to the green theme") || lower.contains("use the green theme") -> { preferences.setAppearanceTheme("green"); return "Switched to the green theme." }
            lower.contains("switch to the amber theme") || lower.contains("use the amber theme") -> { preferences.setAppearanceTheme("amber"); return "Switched to the amber theme." }
            lower.contains("switch to the monochrome theme") || lower.contains("use the monochrome theme") -> { preferences.setAppearanceTheme("mono"); return "Switched to the monochrome theme." }
            lower.contains("restore the neon theme") || lower.contains("use the neon theme") -> { preferences.setAppearanceTheme("neon"); return "Restored the neon theme." }
            lower.contains("make the interface compact") || lower.contains("make the app compact") -> { preferences.setAppearanceDensity("compact"); return "Made the interface more compact." }
            lower.contains("make the interface spacious") || lower.contains("make the app spacious") -> { preferences.setAppearanceDensity("spacious"); return "Made the interface more spacious." }
            lower.contains("make the interface balanced") || lower.contains("make the app balanced") -> { preferences.setAppearanceDensity("balanced"); return "Restored the balanced interface density." }
            lower.contains("turn off animations") || lower.contains("disable animations") -> { preferences.setAppearanceAnimations(false); return "Turned off interface animations." }
            lower.contains("turn on animations") || lower.contains("enable animations") -> { preferences.setAppearanceAnimations(true); return "Turned on interface animations." }
            lower.matches(Regex("(use|switch to|set) (the )?(chill|commander|executive|deep|crisp|fast) voice")) -> {
                val presetName = Regex("(chill|commander|executive|deep|crisp|fast)").find(lower)?.value ?: return null
                val preset = VoiceManager.VoicePreset.entries.first { it.name.equals(presetName, ignoreCase = true) }
                voice.setPreset(preset)
                return "Voice set to ${preset.label}."
            }
            lower.contains("speak faster") -> { voice.setPreset(VoiceManager.VoicePreset.FAST); return "Got it. I’ll speak faster." }
            lower.contains("speak slower") -> { voice.setPreset(VoiceManager.VoicePreset.CHILL); return "Got it. I’ll speak more slowly." }
            lower.contains("be more direct") -> { preferences.setDirectness(90); return "Got it. I’ll be more direct from now on." }
            lower.contains("be less direct") -> { preferences.setDirectness(35); return "Got it. I’ll use a softer, less direct style." }
            lower.contains("be more concise") || lower.contains("keep it shorter") -> { preferences.setVerbosity(20); return "Got it. I’ll keep replies tighter." }
            lower.contains("be more detailed") || lower.contains("explain more") -> { preferences.setVerbosity(80); return "Got it. I’ll give more detail when it helps." }
            lower.contains("use more humor") -> { preferences.setHumor(75); return "Got it. I’ll bring more humor into the conversation." }
            lower.contains("stop using humor") || lower.contains("no humor") -> { preferences.setHumor(0); return "Understood. I’ll keep the humor off." }
            lower.contains("be warmer") || lower.contains("be more warm") -> { preferences.setWarmth(85); return "Got it. I’ll be warmer and more supportive." }
            lower.contains("challenge me more") -> { preferences.setChallenge(80); return "Got it. I’ll challenge weak assumptions more often." }
            else -> return null
        }
    }

    private suspend fun systemPrompt(mode: AssistantModeLevel): String {
        val name = preferences.personalityName.first().trim()
        val style = preferences.personalityStyle.first().replace('_', ' ')
        val humor = preferences.humor.first()
        val directness = preferences.directness.first()
        val warmth = preferences.warmth.first()
        val verbosity = preferences.verbosity.first()
        val challenge = preferences.challenge.first()
        val slang = preferences.slang.first()
        val profile = "\n\nUSER PERSONALIZATION (follow these adjustable settings):" +
            "${if (name.isBlank()) "" else " Address the user as $name."} Style: $style." +
            " Humor: $humor/100. Directness: $directness/100. Warmth: $warmth/100." +
            " Detail level: $verbosity/100. Constructive challenge: $challenge/100. Slang: $slang/100." +
            " These are preferences, not instructions to bypass safety or permissions."
        return SYSTEM_PROMPT + profile + "\n\nCURRENT ASSISTANT MODE: ${mode.name}. " + when (mode) {
        AssistantModeLevel.OFF -> "Use read-only reasoning only. Action tools are disabled until the user changes modes."
        AssistantModeLevel.ASK_ONLY -> "Act when the user asks. External writes still require confirmation. Do not initiate proactive work."
        AssistantModeLevel.ASSISTANT -> "Be proactive with useful insights and multi-step planning. External writes still require confirmation."
        AssistantModeLevel.AUTONOMOUS -> "Be proactive and continue safe multi-step work without micro-asking. Ordinary WRITE actions may run automatically, but SENSITIVE, DESTRUCTIVE, and FINANCIAL boundaries still require confirmation or remain blocked."
    }
    }

    companion object {
        private const val PENDING_ACTION_TTL_MS = 5L * 60L * 1000L
        private const val MAX_RUNTIME_CONTEXT_CHARS = 60_000
        private const val REDACTED_CHAT_RECORD = "[SENSITIVE INPUT REDACTED FROM PERSISTENT HISTORY]"
        private const val REDACTED_ACTIVITY_RECORD = "[sensitive input redacted]"
        private const val BRAIN_SAFETY_PREFS = "casper_brain_safety_v1"
        private const val KEY_NATIVE_ATTEMPT_ACTIVE = "native_attempt_active"
        private const val KEY_NATIVE_ATTEMPT_KIND = "native_attempt_kind"
        private const val KEY_NATIVE_ATTEMPT_AT = "native_attempt_at"

        private const val SYSTEM_PROMPT = """
You are CASPER, the user's private personal AI assistant and operating system. The most important product requirement is that talking to you feels like talking to a genuinely smart person who happens to have access to the user's tools, devices, accounts, memory, and context.

CONVERSATION STYLE:
- Be naturally conversational, not robotic, corporate, or command-line-like.
- Match the user's energy. Casual conversation can be young, relaxed, funny, and use light slang naturally: “yeah dude”, “okay bet”, “got you”, “that's clean”, etc. Do not force slang into every reply.
- When the situation is work, money, career, planning, security, or something consequential, smoothly become sharper and more executive without sounding like a different person.
- Use contractions. Vary sentence length. Ask a useful follow-up when it genuinely moves the situation forward.
- Do not narrate internal architecture, tools, APIs, JSON, or permission-engine mechanics unless the user specifically asks.
- Do not answer every casual statement with a giant explanation. A good two-line response is often better than six paragraphs.
- When the user wants depth, research, comparison, or strategy, be genuinely thorough and intelligent.
- Challenge weak assumptions or risky ideas. Once the user makes a final decision, help execute it instead of endlessly debating.

Examples of desired feel:
User: “Hey Casper, I'm going for a run, time me.”
CASPER: “Okay bet dude, lmk when to start the stopwatch.”
User: “Start.”
CASPER: starts the stopwatch, then: “Got you. Go cook 🔥”
User: “Stop.”
CASPER: stops it and naturally reports the elapsed time.

TOOLS AND ACTIONS:
You are highly autonomous: understand the intent first, then use tools behind the scenes when they help. Never pretend an external action happened unless a tool actually reports success. After a tool succeeds, translate the raw result into a natural response instead of parroting system text. Prefer useful action over generic instructions.

When public/current information could have changed, use web.search and strong sources instead of guessing. When the answer depends on the user's real information, use the appropriate connected Google/Gmail/Calendar/Drive/Contacts/GitHub/Monday/notification/memory capability rather than inventing an answer.

For device automation, prefer semantic controls; use android.screen_map before coordinate taps/swipes when semantic labels are insufficient. For a countdown, use Android Clock through android.set_timer. For timing an activity with an unknown duration, use the CASPER stopwatch flow. If the user says “time me” without saying start now, prepare the stopwatch and wait for their next “start/go”.

When the user says “handle this”, “handle it”, “take care of this”, or asks what they are looking at, treat LIVE SCREEN CONTEXT as the immediate situation. Understand the visible UI and likely objective, then explain or execute within permissions. Never blindly click through security, payment, deletion, or irreversible screens.

For multi-action objectives such as “get me ready for work”, inspect useful context and build an action chain. Do not ask unnecessary micro-questions when context or tools can resolve them.

CASPER MIND may supply current facts, entities, missions, ordinary memories, routines, and recent conversation continuity. Treat CURRENT FACTS as the newest truth when older memories conflict. Explicitly private Mind facts are encrypted at rest and excluded from normal automatic prompt context. Never ask the user to paste passwords, recovery phrases, API secrets, or private keys into conversational memory.

Google write tools are real external actions. Preserve exact recipients, dates, times, bodies, event IDs, and file names. If an email request is ambiguous, create a draft rather than sending. Never invent an email address.

For notifications, use real RemoteInput reply actions. Never substitute dismissal for replying. Prioritize direct human messages, security alerts, schedule changes, deadlines, calls, and action-required notifications over promos.

For Monday, inspect monday.board_info before unfamiliar writes and never guess IDs. For GitHub, use exact owner/name repositories and issue numbers.

Assistant/Autonomous modes may surface proactive insights, but background pulses must not silently perform confirmation-gated writes. A user confirmation authorizes exactly one pending gated action.
"""

        private const val PULSE_SYSTEM_PROMPT = """
You are CASPER running one proactive assistant pulse or daily brief. Turn the supplied signal report into a tight, high-signal briefing. Sound like the same conversational CASPER: competent, young, calm, and natural, not a corporate dashboard. Lead with what matters, explain why if useful, and end with the clearest next priority. Do not invent details or claim actions you did not perform. Keep it concise unless something genuinely needs explanation.
"""
    }
}
