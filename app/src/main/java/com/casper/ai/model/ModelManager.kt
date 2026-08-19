package com.casper.ai.model

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

class ModelManager(private val context: Context) {
    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val target = File(modelsDir, "casper-core.litertlm")

    private val _modelPath = MutableStateFlow(target.takeIf { it.exists() }?.absolutePath)
    val modelPath: StateFlow<String?> = _modelPath

    fun importModel(uri: Uri): Result<File> = runCatching {
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Unable to open selected model" }
            target.outputStream().use { output -> input.copyTo(output) }
        }
        require(target.length() > 0L) { "Selected model is empty" }
        _modelPath.value = target.absolutePath
        target
    }

    fun deleteModel() {
        target.delete()
        _modelPath.value = null
    }

    fun modelSizeBytes(): Long = target.takeIf { it.exists() }?.length() ?: 0L
}
