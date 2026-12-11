package com.casper.ai

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.casper.ai.memory.MemoryStore
import com.casper.ai.mind.MindStore
import com.casper.ai.providers.ProviderConfig
import com.casper.ai.security.SecretStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RuntimeSmokeTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun memorySurvivesStoreReopen() {
        val marker = "casper-test-${System.nanoTime()}"
        MemoryStore(context).apply { addMemory(marker, "permanent", "test", null); close() }
        MemoryStore(context).use { store ->
            assertTrue(store.searchMemories(marker).any { it.content == marker })
            store.forgetMatching(marker)
        }
    }
    @Test fun keystoreSecretSurvivesVaultReopen() {
        val slot = "test-${System.nanoTime()}"
        SecretStore(context).put(slot, "test-value")
        assertEquals("test-value", SecretStore(context).get(slot))
        SecretStore(context).remove(slot)
        assertNull(SecretStore(context).get(slot))
    }
    @Test fun defaultProviderDoesNotSpendOrTransmit() {
        val config = ProviderConfig(context)
        assertTrue(config.localOnly)
        assertEquals("local", config.selected)
        MindStore(context).use { assertNotNull(it.buildMindContext("test")) }
    }
}
