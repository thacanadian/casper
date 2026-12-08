package com.casper.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** CASPER's v0.9 voice surface: selectable installed voices + adaptive chill/executive delivery. */
class VoiceManager(private val context: Context) : TextToSpeech.OnInitListener {
    enum class VoicePreset(val label: String, val rate: Float, val pitch: Float) {
        COMMANDER("Commander", 1.02f, 0.93f),
        CHILL("Chill", 0.96f, 0.96f),
        EXECUTIVE("Executive", 1.07f, 0.91f),
        DEEP("Deep", 0.97f, 0.86f),
        CRISP("Crisp", 1.08f, 1.00f),
        FAST("Fast", 1.16f, 0.94f),
    }

    enum class DeliveryStyle { AUTO, CHILL, EXECUTIVE }

    data class VoiceProfile(
        val engine: String,
        val voiceName: String,
        val locale: String,
        val quality: Int,
        val latency: Int,
        val networkRequired: Boolean,
        val preset: String = VoicePreset.COMMANDER.label,
    )

    data class VoiceOption(
        val name: String,
        val locale: String,
        val quality: Int,
        val latency: Int,
        val networkRequired: Boolean,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val tts = TextToSpeech(context, this)
    private var recognizer: SpeechRecognizer? = null
    private var ttsReady = false
    private val utteranceCounter = AtomicInteger(0)
    private val completionCallbacks = ConcurrentHashMap<String, () -> Unit>()

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { utteranceId?.let { completionCallbacks.remove(it)?.let { callback -> mainHandler.post { callback() } } } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { utteranceId?.let { completionCallbacks.remove(it)?.let { callback -> mainHandler.post { callback() } } } }
            override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { completionCallbacks.remove(it)?.let { callback -> mainHandler.post { callback() } } } }
        })
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (!ttsReady) return
        tts.language = Locale.US
        selectConfiguredVoice()
        applyPreset(currentPreset())
    }

    private fun candidates(): List<Voice> = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
        .filter { voice ->
            voice.locale.language.equals("en", ignoreCase = true) &&
                (voice.locale.country.equals("US", ignoreCase = true) || voice.locale.country.isBlank())
        }
        .filterNot { it.isNetworkConnectionRequired || it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
        .sortedWith(
            compareBy<Voice> { it.isNetworkConnectionRequired }
                .thenByDescending { it.quality }
                .thenBy { it.latency }
                .thenBy { it.name }
        )

    private fun selectConfiguredVoice() {
        val voices = candidates()
        val saved = prefs.getString(KEY_VOICE_NAME, "").orEmpty()
        val selected = voices.firstOrNull { it.name == saved }
            ?: voices.filterNot(Voice::isNetworkConnectionRequired).firstOrNull()
            ?: voices.firstOrNull()
        if (selected != null) runCatching { tts.voice = selected }
    }

    fun availableVoices(): List<VoiceOption> {
        if (!ttsReady) return emptyList()
        return candidates().map {
            VoiceOption(it.name, it.locale.toLanguageTag(), it.quality, it.latency, it.isNetworkConnectionRequired)
        }
    }

    fun selectVoice(name: String): Boolean {
        if (!ttsReady) return false
        val voice = candidates().firstOrNull { it.name == name } ?: return false
        val changed = runCatching { tts.voice = voice }.isSuccess
        if (changed) prefs.edit().putString(KEY_VOICE_NAME, voice.name).apply()
        return changed
    }

    fun currentPreset(): VoicePreset = runCatching {
        VoicePreset.valueOf(prefs.getString(KEY_PRESET, VoicePreset.COMMANDER.name).orEmpty())
    }.getOrDefault(VoicePreset.COMMANDER)

    fun setPreset(preset: VoicePreset) {
        prefs.edit().putString(KEY_PRESET, preset.name).apply()
        if (ttsReady) applyPreset(preset)
    }

    private fun applyPreset(preset: VoicePreset, style: DeliveryStyle = DeliveryStyle.AUTO) {
        val adjusted = when (style) {
            DeliveryStyle.CHILL -> preset.rate * 0.96f to (preset.pitch + 0.02f).coerceAtMost(1.15f)
            DeliveryStyle.EXECUTIVE -> preset.rate * 1.06f to (preset.pitch - 0.01f).coerceAtLeast(0.75f)
            DeliveryStyle.AUTO -> preset.rate to preset.pitch
        }
        tts.setSpeechRate(adjusted.first.coerceIn(0.75f, 1.35f))
        tts.setPitch(adjusted.second.coerceIn(0.72f, 1.18f))
    }

    fun voiceProfile(): VoiceProfile? {
        if (!ttsReady) return null
        val voice = runCatching { tts.voice }.getOrNull() ?: return null
        return VoiceProfile(
            engine = runCatching { tts.defaultEngine }.getOrDefault("Android TTS"),
            voiceName = voice.name,
            locale = voice.locale.toLanguageTag(),
            quality = voice.quality,
            latency = voice.latency,
            networkRequired = voice.isNetworkConnectionRequired,
            preset = currentPreset().label,
        )
    }

    fun previewVoice() {
        speak("Yeah, what's up? Give me the goal and I'll handle the details.", DeliveryStyle.CHILL)
    }

    fun previewExecutive() {
        speak("Here's the priority, the risk, and the next action. I'll keep it tight.", DeliveryStyle.EXECUTIVE)
    }

    fun listen(
        onPartial: (String) -> Unit = {},
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        cancelListening()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            onError("On-device speech requires Android 12 or newer. Audio was not sent online.")
            return
        }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            onError("On-device speech is unavailable. Install offline English speech recognition in Android settings, or type your message. Audio was not sent online.")
            return
        }
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onError(error: Int) = onError(humanSpeechError(error))
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().firstOrNull().orEmpty().trim()
                if (text.isNotBlank()) onResult(text) else onError("I didn't catch that.")
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf(String::isNotBlank)?.let(onPartial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 820L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 520L)
        })
    }

    fun stopListening() { runCatching { recognizer?.stopListening() } }
    fun cancelListening() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    fun speak(text: String, style: DeliveryStyle = DeliveryStyle.AUTO, onDone: (() -> Unit)? = null) {
        val spoken = prepareForSpeech(text)
        if (!ttsReady || runCatching { tts.voice == null || tts.voice.isNetworkConnectionRequired }.getOrDefault(true) || spoken.isBlank()) { onDone?.invoke(); return }
        val resolvedStyle = if (style == DeliveryStyle.AUTO) inferStyle(text) else style
        applyPreset(currentPreset(), resolvedStyle)
        val id = "casper-${utteranceCounter.incrementAndGet()}"
        if (onDone != null) completionCallbacks[id] = onDone
        val result = tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result == TextToSpeech.ERROR) completionCallbacks.remove(id)?.invoke()
    }

    private fun inferStyle(text: String): DeliveryStyle {
        val lower = text.lowercase(Locale.US)
        val executiveSignals = listOf(
            "deadline", "meeting", "calendar", "email", "mission", "priority", "urgent", "security",
            "interview", "work", "client", "customer", "github", "monday", "schedule", "plan", "risk",
        )
        return if (executiveSignals.any(lower::contains) || text.length > 650) DeliveryStyle.EXECUTIVE else DeliveryStyle.CHILL
    }

    internal fun prepareForSpeech(raw: String): String {
        var text = raw.trim()
        if (text.isBlank()) return text
        text = text
            .replace(Regex("```[\\s\\S]*?```"), " I put the technical details on screen. ")
            .replace(Regex("\\[([^]]+)]\\((https?://[^)]+)\\)"), "$1")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("(?m)^#{1,6}\\s*"), "")
            .replace("**", "").replace("__", "").replace("`", "")
            .replace(Regex("\\s+"), " ").trim()
        if (text.length <= MAX_SPOKEN_CHARS) return text
        val window = text.take(MAX_SPOKEN_CHARS)
        val sentenceEnd = maxOf(window.lastIndexOf('.'), window.lastIndexOf('!'), window.lastIndexOf('?'))
        val clipped = if (sentenceEnd > MAX_SPOKEN_CHARS / 2) window.take(sentenceEnd + 1) else window.trimEnd()
        return "$clipped I put the rest on screen."
    }

    fun interruptSpeech(): Boolean {
        val wasSpeaking = isSpeaking()
        completionCallbacks.clear()
        runCatching { tts.stop() }
        return wasSpeaking
    }

    fun isSpeaking(): Boolean = ttsReady && tts.isSpeaking

    fun shutdown() {
        cancelListening()
        completionCallbacks.clear()
        tts.shutdown()
    }

    private fun humanSpeechError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH -> "I didn't catch that."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice recognition is busy."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is missing."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network fallback failed."
        else -> "Speech recognition error $code"
    }

    companion object {
        private const val PREFS = "casper_voice_v09"
        private const val KEY_VOICE_NAME = "selected_voice_name"
        private const val KEY_PRESET = "voice_preset"
        private const val MAX_SPOKEN_CHARS = 1_800
    }
}

