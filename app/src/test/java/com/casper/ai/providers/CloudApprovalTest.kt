package com.casper.ai.providers

import org.junit.Assert.*
import org.junit.Test

class CloudApprovalTest {
    private val site = "https://casper.example"
    @Test fun exactMessageCanBeConsumedOnlyOnce() {
        val approval = CloudApproval { 123L }
        val expected = CloudMessage(site, "plan", "call; review", 7)
        assertEquals(expected, approval.stage(site, "Plan: call; review", 7))
        assertEquals(expected, approval.take(site, 7))
        assertNull(approval.take(site, 7))
    }
    @Test fun staleOrRedirectedConsentFailsClosed() {
        var time = 0L
        val approval = CloudApproval { time }
        approval.stage(site, "hi", 1)
        assertNull(approval.take("https://changed.example", 1))
        approval.stage(site, "hi", 1)
        assertNull(approval.take(site, 2))
        approval.stage(site, "hi", 1)
        time += 120_000
        assertNull(approval.take(site, 1))
        approval.stage(site, "hi", 1)
        assertTrue(approval.discard())
        assertNull(approval.take(site, 1))
    }
    @Test fun rejectsUnsafeOriginsAndOversizeDrafts() {
        for (url in listOf("http://localhost", "$site/private", "$site?q=x", "https://token@example.org", "$site:80")) {
            assertTrue(runCatching { cloudOrigin(url) }.isFailure)
        }
        assertEquals(site, cloudOrigin("$site/"))
        assertTrue(runCatching { CloudApproval { 0L }.stage(site, "x".repeat(4001), 0) }.isFailure)
    }
}
