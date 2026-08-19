package com.casper.ai.services

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class CasperAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        ScreenContextStore.service = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (ScreenContextStore.service === this) ScreenContextStore.service = null
        super.onDestroy()
    }

    fun currentScreenText(maxChars: Int = 6000): String {
        val root = rootInActiveWindow ?: return "I can't read the active screen right now."
        val out = StringBuilder()
        walk(root) { node ->
            if (out.length < maxChars) {
                node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.appendLine(it) }
                node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.appendLine("[$it]") }
            }
        }
        return out.toString().take(maxChars).ifBlank { "The current screen doesn't expose readable text." }
    }

    fun clickByText(query: String): Boolean {
        if (query.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        var candidate: AccessibilityNodeInfo? = null
        walk(root) { node ->
            if (candidate == null) {
                val text = node.text?.toString().orEmpty()
                val description = node.contentDescription?.toString().orEmpty()
                if (text.contains(query, ignoreCase = true) || description.contains(query, ignoreCase = true)) {
                    candidate = node
                }
            }
        }
        var node = candidate ?: return false
        repeat(6) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            node = node.parent ?: return false
        }
        return false
    }

    fun scroll(direction: String): Boolean {
        val root = rootInActiveWindow ?: return false
        var scrollable: AccessibilityNodeInfo? = null
        walk(root) { node -> if (scrollable == null && node.isScrollable) scrollable = node }
        val target = scrollable ?: root
        val action = if (direction.equals("up", ignoreCase = true)) {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        return target.performAction(action)
    }

    fun typeText(value: String): Boolean {
        if (value.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        var editable: AccessibilityNodeInfo? = null
        walk(root) { node ->
            if (editable == null && node.isEditable && (node.isFocused || node.isFocusable)) editable = node
        }
        val target = editable ?: return false
        return target.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        )
    }

    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun recents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    private inline fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo) -> Unit) {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 2500) {
            val node = queue.removeFirst()
            visit(node)
            visited++
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
        }
    }
}
