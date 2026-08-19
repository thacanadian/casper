package com.casper.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Build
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

/**
 * CASPER's voice surface.
 *
 * The LLM owns the personality; this class makes Android's installed TTS sound less like a
 * navigation prompt. Android exposes quality/latency/network metadata for voices but no reliable
 * gender metadata, so CASPER chooses the strongest local US-English voice and applies the user's
 * preferred young-professional delivery through rate/pitch and response cleanup.
 */
class VoiceManager(private val context: Context) : TextToSpeech.OnInitListener {
    data class VoiceProfile(
        val engine: String,
        val voiceName: String,
        val locale: String,
        val quality: Int,
        val latency: Int,
        val networkRequired: Boolean,
    )

    private val tts = TextToSpeech(context, this)
    private var recognizer: SpeechRecognizer? = null
    private var ttsReady = false
    private val utteranceCounter = AtomicInteger(0)
    private val completionCallbacks = ConcurrentHashMap<String, () -> Unit>()

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                utteranceId?.let { completionCallbacks.remove(it)?.invoke() }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceId?.let { completionCallbacks.remove(it)?.invoke() }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                utteranceId?.let { completionCallbacks.remove(it)?.invoke() }
            }
        })
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (!ttsReady) return

        tts.language = Locale.US
        selectCasperVoice()
        // Slightly lower and conversational without turning the system voice into a caricature.
        tts.setSpeechRate(CASPER_SPEECH_RATE)
        tts.setPitch(CASPER_PITCH)
    }

    private fun selectCasperVoice() {
        val voices = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
        val candidates = voices
            .filter { voice ->
                voice.locale.language.equals("en", ignoreCase = true) &&
                    (voice.locale.country.equals("US", ignoreCase = true) || voice.locale.country.isBlank())
            }
            .filterNot { it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }

        val local = candidates.filterNot(Voice::isNetworkConnectionRequired)
        val best = (local.ifEmpty { candidates }).sortedWith(
            compareByDescending<Voice> { it.quality }
                .thenBy { it.latency }
                .thenBy { it.name }
        ).firstOrNull()

        if (best != null) runCatching { tts.voice = best }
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
        )
    }

    fun previewVoice() {
        speak("Yeah, what's up? Give me the goal and I'll handle the details.")
    }

    fun listen(
        onPartial: (String) -> Unit = {},
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        cancelListening()
        val canUseOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        recognizer = if (canUseOnDevice) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onError(error: Int) = onError(humanSpeechError(error))
            override fun onResults(results: Bundle?) {
                val alternatives = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val text = alternatives.firstOrNull().orEmpty().trim()
                if (text.isNotBlank()) onResult(text) else onError("I didn't catch that.")
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    ?.takeIf(String::isNotBlank)
                    ?.let(onPartial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 600L)
        })
    }

    fun stopListening() {
        runCatching { recognizer?.stopListening() }
    }

    fun cancelListening() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        val spoken = prepareForSpeech(text)
        if (!ttsReady || spoken.isBlank()) {
            onDone?.invoke()
            return
        }
        val id = "casper-${utteranceCounter.incrementAndGet()}"
        if (onDone != null) completionCallbacks[id] = onDone
        val result = tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result == TextToSpeech.ERROR) completionCallbacks.remove(id)?.invoke()
    }

    /**
     * Keep the rich response on screen, but don't make CASPER literally read Markdown, JSON,
     * citations, or giant URLs out loud. Long voice answers end naturally and point to the UI.
     */
    internal fun prepareForSpeech(raw: String): String {
        var text = raw.trim()
        if (text.isBlank()) return text

        text = text
            .replace(Regex("```[\\s\\S]*?```"), " I put the technical details on screen. ")
            .replace(Regex("\\[([^]]+)]\\((https?://[^)]+)\\)"), "$1")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("(?m)^#{1,6}\\s*"), "")
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (text.length <= MAX_SPOKEN_CHARS) return text
        val window = text.take(MAX_SPOKEN_CHARS)
        val sentenceEnd = maxOf(window.lastIndexOf('.'), window.lastIndexOf('!'), window.lastIndexOf('?'))
        val clipped = if (sentenceEnd > MAX_SPOKEN_CHARS / 2) window.take(sentenceEnd + 1) else window.trimEnd()
        return "$clipped I put the rest on screen."
    }

    /** Stop speech without allowing an obsolete completion callback to close the live session. */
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
        private const val CASPER_SPEECH_RATE = 1.02f
        private const val CASPER_PITCH = 0.93f
        private const val MAX_SPOKEN_CHARS = 1_800
    }
}
