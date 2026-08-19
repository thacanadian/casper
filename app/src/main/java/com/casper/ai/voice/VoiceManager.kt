package com.casper.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class VoiceManager(private val context: Context) : TextToSpeech.OnInitListener {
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
        if (ttsReady) {
            tts.language = Locale.US
            // Slightly faster than stock Android TTS without sounding rushed.
            tts.setSpeechRate(1.04f)
            tts.setPitch(0.98f)
        }
    }

    fun listen(
        onPartial: (String) -> Unit = {},
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        cancelListening()
        recognizer = if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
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
        if (!ttsReady || text.isBlank()) {
            onDone?.invoke()
            return
        }
        val id = "casper-${utteranceCounter.incrementAndGet()}"
        if (onDone != null) completionCallbacks[id] = onDone
        val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (result == TextToSpeech.ERROR) completionCallbacks.remove(id)?.invoke()
    }

    /**
     * Stop speech without firing the old completion callback. Presence owns the next state
     * after an interruption, so a cancelled response cannot accidentally close the session.
     */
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
}
