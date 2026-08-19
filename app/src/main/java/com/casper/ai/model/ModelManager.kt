package com.casper.ai.model

import android.content.Context
import android.net.Uri
import com.casper.ai.security.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class ModelManager(private val context: Context) {
    data class ModelSpec(
        val id: String,
        val label: String,
        val description: String,
        val approxBytes: Long,
        val downloadUrl: String,
        val licenseUrl: String,
    )

    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("casper_models", Context.MODE_PRIVATE)
    private val secrets = SecretStore(context)

    private val initialModel = prefs.getString(KEY_ACTIVE_MODEL, null)
        ?.let(::File)
        ?.takeIf { it.exists() }
        ?: File(modelsDir, "casper-core.litertlm").takeIf { it.exists() }

    private val _modelPath = MutableStateFlow(initialModel?.absolutePath)
    val modelPath: StateFlow<String?> = _modelPath

    private val _downloadProgress = MutableStateFlow<Int?>(null)
    val downloadProgress: StateFlow<Int?> = _downloadProgress

    private val _downloadLabel = MutableStateFlow<String?>(null)
    val downloadLabel: StateFlow<String?> = _downloadLabel

    fun hasHuggingFaceToken(): Boolean = secrets.has(SecretStore.HUGGING_FACE_TOKEN)

    fun saveHuggingFaceToken(token: String) {
        secrets.put(SecretStore.HUGGING_FACE_TOKEN, token.trim())
    }

    fun removeHuggingFaceToken() {
        secrets.remove(SecretStore.HUGGING_FACE_TOKEN)
    }

    fun importModel(uri: Uri): Result<File> = runCatching {
        val target = File(modelsDir, "manual.litertlm")
        val temp = File(modelsDir, "manual.litertlm.part").apply { delete() }
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Unable to open selected model" }
            BufferedOutputStream(temp.outputStream()).use { output -> input.copyTo(output, DOWNLOAD_BUFFER_BYTES) }
        }
        require(temp.length() > 0L) { "Selected model is empty" }
        installTemp(temp, target)
    }

    suspend fun downloadModel(spec: ModelSpec): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val token = secrets.get(SecretStore.HUGGING_FACE_TOKEN)
                ?: error("Add a Hugging Face token in Settings first, and accept the Gemma license for this model.")
            val target = File(modelsDir, "${spec.id}.litertlm")
            val temp = File(modelsDir, "${spec.id}.litertlm.part").apply { delete() }
            _downloadLabel.value = spec.label
            _downloadProgress.value = 0

            val connection = (URL(spec.downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("User-Agent", "CASPER-Android/0.3.1")
                setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                val status = connection.responseCode
                if (status !in 200..299) {
                    val detail = connection.errorStream?.bufferedReader()?.use { it.readText().take(400) }.orEmpty()
                    error(
                        when (status) {
                            401, 403 -> "Hugging Face denied access. Check the token and make sure you accepted this model's Gemma license."
                            else -> "Model download failed with HTTP $status${if (detail.isBlank()) "." else ": $detail"}"
                        }
                    )
                }

                val expected = connection.contentLengthLong.takeIf { it > 0L } ?: spec.approxBytes
                val requiredSpace = expected + 300L * 1024L * 1024L
                require(modelsDir.usableSpace > requiredSpace) {
                    "Not enough free storage. CASPER needs about ${formatBytes(requiredSpace)} available for this model."
                }

                var downloaded = 0L
                var lastProgress = -1
                BufferedInputStream(connection.inputStream, DOWNLOAD_BUFFER_BYTES).use { input ->
                    BufferedOutputStream(temp.outputStream(), DOWNLOAD_BUFFER_BYTES).use { output ->
                        val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            output.write(buffer, 0, count)
                            downloaded += count
                            val progress = ((downloaded * 100L) / expected.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                            if (progress != lastProgress) {
                                lastProgress = progress
                                _downloadProgress.value = progress
                            }
                        }
                    }
                }
                require(temp.length() > 10L * 1024L * 1024L) { "Downloaded model file is unexpectedly small." }
                _downloadProgress.value = 100
                installTemp(temp, target)
            } finally {
                connection.disconnect()
            }
        }.also {
            if (it.isFailure) {
                _downloadProgress.value = null
                _downloadLabel.value = null
            } else {
                _downloadProgress.value = 100
            }
        }
    }

    fun deleteModel() {
        modelsDir.listFiles()?.filter { it.extension == "litertlm" || it.name.endsWith(".part") }?.forEach { it.delete() }
        prefs.edit().remove(KEY_ACTIVE_MODEL).apply()
        _modelPath.value = null
        _downloadProgress.value = null
        _downloadLabel.value = null
    }

    fun modelSizeBytes(): Long = _modelPath.value?.let(::File)?.takeIf { it.exists() }?.length() ?: 0L

    private fun installTemp(temp: File, target: File): File {
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output, DOWNLOAD_BUFFER_BYTES) } }
            temp.delete()
        }
        require(target.exists() && target.length() > 0L) { "CASPER could not install the model file." }

        // Keep only one active local model to avoid silently consuming several gigabytes.
        modelsDir.listFiles()?.filter {
            it.extension == "litertlm" && it.absolutePath != target.absolutePath
        }?.forEach { it.delete() }

        prefs.edit().putString(KEY_ACTIVE_MODEL, target.absolutePath).apply()
        _modelPath.value = target.absolutePath
        return target
    }

    private fun formatBytes(bytes: Long): String {
        val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) "%.1f GB".format(gb) else "%.0f MB".format(bytes.toDouble() / (1024.0 * 1024.0))
    }

    companion object {
        private const val KEY_ACTIVE_MODEL = "active_model_path"
        private const val DOWNLOAD_BUFFER_BYTES = 1024 * 1024

        val LITE_MODEL = ModelSpec(
            id = "gemma3-1b",
            label = "CASPER Lite · Gemma 3 1B",
            description = "~584 MB. Fastest install and lowest memory use; best for basic conversation and tool routing.",
            approxBytes = 584L * 1024L * 1024L,
            downloadUrl = "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.litertlm?download=true",
            licenseUrl = "https://huggingface.co/litert-community/Gemma3-1B-IT",
        )

        val FULL_MODEL = ModelSpec(
            id = "gemma3n-e2b",
            label = "CASPER Full · Gemma 3n E2B",
            description = "~3.4 GB. Stronger local reasoning and the better long-term phone brain; multimodal-capable model family.",
            approxBytes = 3_389L * 1024L * 1024L,
            downloadUrl = "https://huggingface.co/google/gemma-3n-E2B-it-litert-lm/resolve/main/gemma-3n-E2B-it-int4.litertlm?download=true",
            licenseUrl = "https://huggingface.co/google/gemma-3n-E2B-it-litert-lm",
        )
    }
}
