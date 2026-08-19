package com.casper.ai.ai

interface CasperBrain {
    suspend fun respond(system: String, prompt: String, memoryContext: String): String
}
