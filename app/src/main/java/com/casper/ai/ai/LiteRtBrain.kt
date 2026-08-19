package com.casper.ai.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

class LiteRtBrain(private val context: Context) : CasperBrain {
    private var engine: Engine? = null

    suspend fun load(modelPath: String): Boolean = withContext(Dispatchers.IO) {
        close()
        runCatching {
            val gpuEngine = Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.GPU(),
                    cacheDir = context.cacheDir.path
                )
            )
            gpuEngine.initialize()
            engine = gpuEngine
        }.recoverCatching {
            val cpuEngine = Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.CPU(),
                    cacheDir = context.cacheDir.path
                )
            )
            cpuEngine.initialize()
            engine = cpuEngine
        }.isSuccess
    }

    override suspend fun respond(system: String, prompt: String, memoryContext: String): String = withContext(Dispatchers.IO) {
        val liveEngine = engine ?: error("CASPER local model is not loaded")
        val conversation = liveEngine.createConversation()
        try {
            val fullPrompt = buildString {
                appendLine(system.trim())
                if (memoryContext.isNotBlank()) {
                    appendLine()
                    appendLine("Relevant CASPER memory:")
                    appendLine(memoryContext)
                }
                appendLine()
                append("User: ")
                append(prompt)
            }
            val out = StringBuilder()
            conversation.sendMessageAsync(fullPrompt).collect { message ->
                out.append(message.toString())
            }
            out.toString().trim().ifBlank { "I finished processing that, but the local model returned no text." }
        } finally {
            conversation.close()
        }
    }

    fun close() {
        runCatching { engine?.close() }
        engine = null
    }
}
