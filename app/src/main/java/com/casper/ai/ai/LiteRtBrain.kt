package com.casper.ai.ai

import android.content.Context
import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * v0.9.1 stability path: serialize inference and cap prompt payloads so a phone is not handed an
 * unbounded agent transcript. Samsung devices default to CPU-first because native GPU failures can
 * terminate the whole Android process before Kotlin gets an exception to catch.
 */
class LiteRtBrain(private val context: Context) : CasperBrain {
    private var engine: Engine? = null
    private val inferenceMutex = Mutex()
    @Volatile private var backendLabel: String = "none"

    suspend fun load(modelPath: String): Boolean = withContext(Dispatchers.IO) {
        close()
        val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        val backends = if (samsung) listOf("cpu", "gpu") else listOf("gpu", "cpu")
        backends.any { candidate ->
            runCatching {
                val backend = if (candidate == "cpu") Backend.CPU() else Backend.GPU()
                val candidateEngine = Engine(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = backend,
                        cacheDir = context.cacheDir.path,
                    )
                )
                candidateEngine.initialize()
                engine = candidateEngine
                backendLabel = candidate
            }.isSuccess
        }
    }

    override suspend fun respond(system: String, prompt: String, memoryContext: String): String = withContext(Dispatchers.IO) {
        inferenceMutex.withLock {
            val liveEngine = engine ?: error("CASPER local model is not loaded")
            val conversation = liveEngine.createConversation()
            try {
                val safeSystem = system.trim().take(MAX_SYSTEM_CHARS)
                val safeMemory = memoryContext.takeLast(MAX_MEMORY_CHARS)
                val safePrompt = prompt.takeLast(MAX_PROMPT_CHARS)
                val fullPrompt = buildString {
                    appendLine(safeSystem)
                    if (safeMemory.isNotBlank()) {
                        appendLine()
                        appendLine("Relevant CASPER context:")
                        appendLine(safeMemory)
                    }
                    appendLine()
                    append("User: ")
                    append(safePrompt)
                }.take(MAX_TOTAL_PROMPT_CHARS)

                val out = StringBuilder()
                conversation.sendMessageAsync(fullPrompt).collect { message ->
                    if (out.length < MAX_RESPONSE_CHARS) out.append(message.toString())
                }
                out.toString().trim().ifBlank { "I finished processing that, but the local model returned no text." }
            } finally {
                conversation.close()
            }
        }
    }

    fun backend(): String = backendLabel

    fun close() {
        runCatching { engine?.close() }
        engine = null
        backendLabel = "none"
    }

    companion object {
        private const val MAX_SYSTEM_CHARS = 12_000
        private const val MAX_MEMORY_CHARS = 6_000
        private const val MAX_PROMPT_CHARS = 7_000
        private const val MAX_TOTAL_PROMPT_CHARS = 24_000
        private const val MAX_RESPONSE_CHARS = 12_000
    }
}
