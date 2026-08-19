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
        "web.search" to ActionRisk.READ_ONLY,
        "web.read" to ActionRisk.READ_ONLY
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
web.search(query,count) - Search the live public web. Use this whenever current or external information could matter. Returns numbered sources with URLs and snippets.
web.read(url) - Read a public webpage or text-based PDF after redirect and private-network safety checks. PDF text extraction is available on Android 15/API 35+.
""".trim()
}
