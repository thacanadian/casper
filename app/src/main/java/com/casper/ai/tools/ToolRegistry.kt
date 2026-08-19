package com.casper.ai.tools

import com.casper.ai.permissions.ActionRisk

class ToolRegistry(private val router: ToolRouter) {
    private val risks = mapOf(
        "android.open_app" to ActionRisk.LOW,
        "android.home" to ActionRisk.LOW,
        "android.back" to ActionRisk.LOW,
        "android.recents" to ActionRisk.LOW,
        "android.read_screen" to ActionRisk.READ_ONLY,
        "android.tap" to ActionRisk.WRITE,
        "android.scroll" to ActionRisk.LOW,
        "android.type_text" to ActionRisk.SENSITIVE,
        "android.navigate" to ActionRisk.LOW,
        "android.set_alarm" to ActionRisk.WRITE,
        "notifications.recent" to ActionRisk.READ_ONLY,
        "memory.search" to ActionRisk.READ_ONLY,
        "memory.remember" to ActionRisk.WRITE,
        "research.search" to ActionRisk.READ_ONLY,
        "research.read" to ActionRisk.READ_ONLY
    )

    fun normalize(call: ToolCall): ToolCall? {
        val risk = risks[call.name] ?: return null
        return call.copy(risk = risk)
    }

    fun execute(call: ToolCall): ToolResult = router.execute(call)

    fun catalog(): String = """
android.open_app(name) - Open an installed Android app.
android.home() - Go to the Android home screen.
android.back() - Perform Android Back.
android.recents() - Open recent apps.
android.read_screen() - Read text/content descriptions exposed by the active screen.
android.tap(target) - Tap a visible UI element by text or content description.
android.scroll(direction) - Scroll the active screen; direction is up or down.
android.type_text(text) - Enter text into the focused/available editable field. Requires confirmation.
android.navigate(destination) - Open navigation to a destination.
android.set_alarm(time) - Open Android alarm creation for a requested time. Requires confirmation.
notifications.recent(limit) - Read recently captured Android notifications.
memory.search(query) - Search CASPER memory text.
memory.remember(content) - Save a permanent CASPER memory. Requires confirmation.
research.search(query,count) - Search the public web. Returns numbered sources with URL, snippet, age, and a heuristic source-quality hint.
research.read(url,max_chars) - Read a public HTTP/HTTPS webpage after SSRF/private-network checks. Returns citation-ready source text.
""".trim()
}
