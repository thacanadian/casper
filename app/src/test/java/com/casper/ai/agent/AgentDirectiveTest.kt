package com.casper.ai.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentDirectiveTest {
    @Test
    fun parsesExactToolJson() {
        val directive = AgentDirective.parse(
            """{"kind":"tool","tool":"web.search","arguments":{"query":"android 16"},"reason":"current info"}"""
        )
        assertTrue(directive is AgentDirective.UseTool)
        val call = (directive as AgentDirective.UseTool).call
        assertEquals("web.search", call.name)
        assertEquals("android 16", call.arguments["query"])
    }

    @Test
    fun extractsToolJsonFromFencedOrChattyModelOutput() {
        val directive = AgentDirective.parse(
            """Sure — I'll check.\n```json\n{"kind":"tool","tool":"google.gmail.search","arguments":{"query":"is:unread"},"reason":"check mail"}\n```"""
        )
        assertTrue(directive is AgentDirective.UseTool)
        assertEquals("google.gmail.search", (directive as AgentDirective.UseTool).call.name)
    }

    @Test
    fun bracesInsideStringsDoNotBreakBalancedExtraction() {
        val directive = AgentDirective.parse(
            """Result: {"kind":"tool","tool":"github.create_issue","arguments":{"body":"Handle object {x: 1} safely","title":"Parser"}} thanks"""
        )
        assertTrue(directive is AgentDirective.UseTool)
        assertEquals("Handle object {x: 1} safely", (directive as AgentDirective.UseTool).call.arguments["body"])
    }

    @Test
    fun malformedOutputStaysFinalText() {
        val raw = "I think the tool should be used, but this is not JSON."
        val directive = AgentDirective.parse(raw)
        assertTrue(directive is AgentDirective.Final)
        assertEquals(raw, (directive as AgentDirective.Final).message)
    }
}
