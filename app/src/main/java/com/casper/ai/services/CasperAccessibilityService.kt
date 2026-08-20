package com.casper.ai.services

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.casper.ai.settings.AccessibilityControlPreferences

class CasperAccessibilityService : AccessibilityService() {
    private val controls by lazy { AccessibilityControlPreferences(applicationContext) }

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
        if (!controls.screenAwareness) return "CASPER screen awareness is disabled in Accessibility Controls."
        val root = rootInActiveWindow ?: return "I can't read the active screen right now."
        val out = StringBuilder()
        walk(root) { node ->
            if (out.length < maxChars) {
                if (isProtected(node)) {
                    out.appendLine("[protected sensitive field]")
                } else {
                    node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.appendLine(it) }
                    node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.appendLine("[$it]") }
                }
            }
        }
        return out.toString().take(maxChars).ifBlank { "The current screen doesn't expose readable text." }
    }

    fun screenMap(maxNodes: Int = 90, maxChars: Int = 12_000): String {
        if (!controls.screenAwareness) return "CASPER screen awareness is disabled in Accessibility Controls."
        val root = rootInActiveWindow ?: return "I can't map the active screen right now."
        val nodeLimit = if (controls.detailedScreenMaps) maxNodes.coerceAtMost(140) else maxNodes.coerceAtMost(55)
        val charLimit = if (controls.detailedScreenMaps) maxChars.coerceAtMost(18_000) else maxChars.coerceAtMost(7_000)
        val rows = mutableListOf<String>()
        val packageName = root.packageName?.toString().orEmpty()
        walk(root) { node ->
            if (rows.size >= nodeLimit) return@walk
            val protected = isProtected(node)
            val text = if (protected) "[protected sensitive field]" else node.text?.toString()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            val desc = if (protected) "" else node.contentDescription?.toString()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            val interactive = node.isClickable || node.isEditable || node.isScrollable || node.isCheckable || node.isFocusable
            if (text.isBlank() && desc.isBlank() && !interactive) return@walk

            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() <= 0 || rect.height() <= 0) return@walk
            val label = when {
                text.isNotBlank() && desc.isNotBlank() && !text.equals(desc, ignoreCase = true) -> "$text · $desc"
                text.isNotBlank() -> text
                desc.isNotBlank() -> desc
                else -> "(unlabeled ${node.className?.toString()?.substringAfterLast('.').orEmpty()})"
            }.take(220)
            val flags = buildList {
                if (node.isClickable) add("click")
                if (node.isEditable) add("edit")
                if (node.isScrollable) add("scroll")
                if (node.isCheckable) add(if (node.isChecked) "checked" else "checkable")
                if (node.isFocused) add("focused")
                if (node.isSelected) add("selected")
                if (!node.isEnabled) add("disabled")
                if (protected) add("protected")
            }.joinToString(",")
            rows += buildString {
                append("[UI ${rows.size + 1}] \"")
                append(label.replace('"', '\''))
                append("\"")
                node.className?.toString()?.substringAfterLast('.')?.takeIf { it.isNotBlank() }?.let { append(" class=$it") }
                append(" bounds=[${rect.left},${rect.top},${rect.right},${rect.bottom}]")
                append(" center=(${rect.centerX()},${rect.centerY()})")
                if (flags.isNotBlank()) append(" flags=$flags")
                node.viewIdResourceName?.takeIf { it.isNotBlank() }?.let { append(" id=${it.substringAfterLast('/')}") }
            }
        }
        return buildString {
            appendLine("ACTIVE PACKAGE: ${packageName.ifBlank { "unknown" }}")
            appendLine("VISIBLE UI MAP")
            append(rows.joinToString("\n").take(charLimit))
        }.trim().ifBlank { "The current screen exposes no mappable UI elements." }
    }

    fun clickByText(query: String): Boolean {
        if (!controls.semanticTaps || query.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        var exact: AccessibilityNodeInfo? = null
        var partial: AccessibilityNodeInfo? = null
        walk(root) { node ->
            if (exact == null && !isProtected(node)) {
                val text = node.text?.toString().orEmpty()
                val description = node.contentDescription?.toString().orEmpty()
                if (text.equals(query, ignoreCase = true) || description.equals(query, ignoreCase = true)) exact = node
                else if (partial == null && (text.contains(query, ignoreCase = true) || description.contains(query, ignoreCase = true))) partial = node
            }
        }
        var node = exact ?: partial ?: return false
        repeat(7) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            node = node.parent ?: return false
        }
        return false
    }

    fun scroll(direction: String): Boolean {
        if (!controls.gestureControl) return false
        val root = rootInActiveWindow ?: return false
        var scrollable: AccessibilityNodeInfo? = null
        walk(root) { node -> if (scrollable == null && node.isScrollable) scrollable = node }
        val target = scrollable ?: root
        val action = if (direction.equals("up", ignoreCase = true)) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        return target.performAction(action)
    }

    fun typeText(value: String): Boolean {
        if (!controls.textEntry || value.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        var focusedEditable: AccessibilityNodeInfo? = null
        var fallbackEditable: AccessibilityNodeInfo? = null
        walk(root) { node ->
            if (node.isEditable && !(controls.protectSensitiveFields && node.isPassword)) {
                if (node.isFocused && focusedEditable == null) focusedEditable = node
                if (fallbackEditable == null) fallbackEditable = node
            }
        }
        val target = focusedEditable ?: fallbackEditable ?: return false
        if (controls.protectSensitiveFields && target.isPassword) return false
        if (!target.isFocused) target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return target.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) },
        )
    }

    fun tapCoordinates(x: Int, y: Int): Boolean {
        if (!controls.gestureControl || x < 0 || y < 0) return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 80L)).build()
        return dispatchGesture(gesture, null, null)
    }

    fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long = 350L): Boolean {
        if (!controls.gestureControl || listOf(startX, startY, endX, endY).any { it < 0 }) return false
        val path = Path().apply { moveTo(startX.toFloat(), startY.toFloat()); lineTo(endX.toFloat(), endY.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(120L, 2_500L)))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun home(): Boolean = controls.globalNavigation && performGlobalAction(GLOBAL_ACTION_HOME)
    fun back(): Boolean = controls.globalNavigation && performGlobalAction(GLOBAL_ACTION_BACK)
    fun recents(): Boolean = controls.globalNavigation && performGlobalAction(GLOBAL_ACTION_RECENTS)

    private fun isProtected(node: AccessibilityNodeInfo): Boolean = controls.protectSensitiveFields && node.isPassword

    private inline fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo) -> Unit) {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 3000) {
            val node = queue.removeFirst()
            visit(node)
            visited++
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
        }
    }
}
