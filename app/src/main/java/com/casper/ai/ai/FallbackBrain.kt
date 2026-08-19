package com.casper.ai.ai

class FallbackBrain : CasperBrain {
    override suspend fun respond(system: String, prompt: String, memoryContext: String): String {
        return "Local model isn't installed yet. I can already handle several Android commands and memory, but import a .litertlm model in Settings to activate my local reasoning core."
    }
}
