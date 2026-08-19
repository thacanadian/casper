package com.casper.ai.presence

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class SherpaWakeWordEngine(
    private val context: Context,
    private val models: WakeWordModelManager,
) {
    private val running = AtomicBoolean(false)
    private var spotter: KeywordSpotter? = null
    private var stream: OnlineStream? = null
    private var audioRecord: AudioRecord? = null
    private var worker: Thread? = null

    fun isRunning(): Boolean = running.get()

    @Synchronized
    fun start(onWake: (String) -> Unit): Result<Unit> = runCatching {
        check(models.isInstalled()) { "CASPER wake model is not installed." }
        check(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) { "Microphone permission is required for wake-word detection." }
        if (running.get()) return@runCatching

        val kws = spotter ?: createSpotter().also { spotter = it }
        val liveStream = kws.createStream()
        check(liveStream.ptr != 0L) { "Unable to create wake-word stream." }
        stream = liveStream

        val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, AUDIO_FORMAT)
        check(minBytes > 0) { "Android could not allocate a microphone buffer." }
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            CHANNEL,
            AUDIO_FORMAT,
            maxOf(minBytes * 2, SAMPLE_RATE / 5 * 2),
        )
        check(record.state == AudioRecord.STATE_INITIALIZED) { "CASPER could not initialize the microphone." }
        audioRecord = record
        record.startRecording()
        running.set(true)

        worker = thread(name = "casper-wake-word", isDaemon = true) {
            val shortBuffer = ShortArray(SAMPLE_RATE / 10)
            try {
                while (running.get()) {
                    val read = record.read(shortBuffer, 0, shortBuffer.size)
                    if (read <= 0) continue
                    val samples = FloatArray(read) { i -> shortBuffer[i] / 32768.0f }
                    liveStream.acceptWaveform(samples, sampleRate = SAMPLE_RATE)
                    while (running.get() && kws.isReady(liveStream)) {
                        kws.decode(liveStream)
                        val keyword = kws.getResult(liveStream).keyword
                        if (keyword.isNotBlank()) {
                            kws.reset(liveStream)
                            running.set(false)
                            onWake(keyword)
                            break
                        }
                    }
                }
            } finally {
                runCatching { record.stop() }
                record.release()
                runCatching { liveStream.release() }
                synchronized(this@SherpaWakeWordEngine) {
                    if (audioRecord === record) audioRecord = null
                    if (stream === liveStream) stream = null
                    worker = null
                }
            }
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        runCatching { audioRecord?.stop() }
    }

    @Synchronized
    fun destroy() {
        stop()
        worker?.takeIf { it !== Thread.currentThread() }?.join(1_000)
        worker = null
        stream = null
        audioRecord = null
        runCatching { spotter?.release() }
        spotter = null
    }

    private fun createSpotter(): KeywordSpotter {
        val config = KeywordSpotterConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = models.encoder.absolutePath,
                    decoder = models.decoder.absolutePath,
                    joiner = models.joiner.absolutePath,
                ),
                tokens = models.tokens.absolutePath,
                numThreads = 1,
                provider = "cpu",
                modelingUnit = "cjkchar",
            ),
            maxActivePaths = 4,
            keywordsFile = models.keywords.absolutePath,
            keywordsScore = 2.2f,
            keywordsThreshold = 0.22f,
            numTrailingBlanks = 1,
        )
        return KeywordSpotter(config = config)
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }
}
