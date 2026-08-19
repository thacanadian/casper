package com.casper.ai.presence

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class WakeWordModelManager(private val context: Context) {
    private val modelDir = File(context.filesDir, "wake/casper-kws").apply { mkdirs() }
    private val archiveFile = File(context.cacheDir, "casper-kws.tar.bz2")

    val encoder = File(modelDir, ENCODER)
    val decoder = File(modelDir, DECODER)
    val joiner = File(modelDir, JOINER)
    val tokens = File(modelDir, TOKENS)
    val keywords = File(modelDir, KEYWORDS)

    fun isInstalled(): Boolean = requiredFiles().all { it.exists() && it.length() > 0L }

    suspend fun ensureInstalled(onProgress: (Int) -> Unit = {}): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (isInstalled()) return@runCatching
            modelDir.mkdirs()
            downloadArchive(onProgress)
            extractSelectedFiles()
            writeKeywords()
            archiveFile.delete()
            check(isInstalled()) { "Wake-word model installation did not produce every required file." }
        }
    }

    fun clear() {
        modelDir.deleteRecursively()
        archiveFile.delete()
    }

    private fun requiredFiles() = listOf(encoder, decoder, joiner, tokens, keywords)

    private fun downloadArchive(onProgress: (Int) -> Unit) {
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "CASPER-Android/0.3")
        }
        connection.connect()
        check(connection.responseCode in 200..299) { "Wake model download failed with HTTP ${connection.responseCode}." }
        val expected = connection.contentLengthLong.coerceAtLeast(1L)
        var downloaded = 0L
        BufferedInputStream(connection.inputStream).use { input ->
            BufferedOutputStream(archiveFile.outputStream()).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
                while (true) {
                    val count = input.read(buffer)
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    downloaded += count
                    onProgress(((downloaded * 100L) / expected).toInt().coerceIn(0, 100))
                }
            }
        }
        connection.disconnect()
        check(archiveFile.length() > 1_000_000L) { "Wake model archive appears incomplete." }
    }

    private fun extractSelectedFiles() {
        val wanted = mapOf(
            ENCODER to encoder,
            DECODER to decoder,
            JOINER to joiner,
            TOKENS to tokens,
        )
        val found = mutableSetOf<String>()
        BZip2CompressorInputStream(BufferedInputStream(archiveFile.inputStream())).use { bz ->
            TarArchiveInputStream(bz).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    if (!entry.isFile) continue
                    val baseName = entry.name.substringAfterLast('/')
                    val target = wanted[baseName] ?: continue
                    BufferedOutputStream(target.outputStream()).use { out -> tar.copyTo(out) }
                    found += baseName
                }
            }
        }
        val missing = wanted.keys - found
        check(missing.isEmpty()) { "Wake archive was missing: ${missing.joinToString()}" }
    }

    private fun writeKeywords() {
        // CMU-style phone tokens for CASPER and HEY CASPER. Per-keyword boost/threshold values
        // are intentionally conservative until we tune false-positive/recall behavior on device.
        keywords.writeText(
            """
K AE1 S P ER0 :2.2 #0.22 @CASPER
HH EY1 K AE1 S P ER0 :2.2 #0.22 @HEY_CASPER
""".trimIndent() + "\n"
        )
    }

    companion object {
        private const val MODEL_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2"
        private const val ENCODER = "encoder-epoch-13-avg-2-chunk-8-left-64.int8.onnx"
        private const val DECODER = "decoder-epoch-13-avg-2-chunk-8-left-64.onnx"
        private const val JOINER = "joiner-epoch-13-avg-2-chunk-8-left-64.int8.onnx"
        private const val TOKENS = "tokens.txt"
        private const val KEYWORDS = "keywords.txt"
    }
}
