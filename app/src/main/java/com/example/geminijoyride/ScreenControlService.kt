package com.example.geminijoyride

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class ScreenControlService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ScreenControlService? = null
    }

    var overlay: Overlay? = null
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        overlay = Overlay(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Zero overhead: no UI tree scraping on accessibility events
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        overlay?.hide()
        super.onDestroy()
    }

    private fun send(gesture: GestureDescription) {
        dispatchGesture(gesture, null, null)
    }

    // Ids keep rising, so an id from an old list can never hit a different control
    private var nextId = 1
    private val elements = HashMap<Int, AccessibilityNodeInfo>()

    private fun labelOf(node: AccessibilityNodeInfo, depth: Int = 0): String {
        if (node.isPassword) return "password field"
        val own = node.text?.toString()?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            ?: node.hintText?.toString()
        if (own != null || depth >= 3) return own.orEmpty()
        return (0 until node.childCount).mapNotNull { node.getChild(it) }
            .map { labelOf(it, depth + 1) }.filter { it.isNotBlank() }.joinToString(" ")
    }

    // Lists the visible controls and texts, with their centres on the 0-1000 scale
    @Synchronized
    fun describeScreen(width: Int, height: Int): String {
        elements.clear()
        val root = rootInActiveWindow ?: return ""
        val out = StringBuilder()
        fun walk(node: AccessibilityNodeInfo) {
            if (elements.size >= 120) return
            val control = node.isClickable || node.isEditable || node.isCheckable
            val hasText = !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()
            if (node.isVisibleToUser && (control || hasText)) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (!r.isEmpty) {
                    val id = nextId++
                    elements[id] = node
                    val kind = if (node.isEditable) "input" else if (control) "button" else "text"
                    val state = if (node.isCheckable) (if (node.isChecked) " on" else " off") else ""
                    val label = labelOf(node).replace('\n', ' ').take(120).ifBlank { "unlabelled" }
                    out.append("$id $kind$state \"$label\" at ${r.centerX() * 1000 / width},${r.centerY() * 1000 / height}\n")
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::walk)
        }
        walk(root)
        return out.toString()
    }

    @Synchronized
    fun tapElement(id: Int): Boolean {
        val node = elements[id] ?: return false
        if (!node.refresh() || !node.isVisibleToUser) return false
        val r = Rect()
        node.getBoundsInScreen(r)
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            overlay?.flyTo(r.exactCenterX(), r.exactCenterY())
        } else {
            tap(r.exactCenterX(), r.exactCenterY())
        }
        return true
    }

    fun tap(x: Float, y: Float, durationMs: Long = 25L) {
        overlay?.flyTo(x, y)
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        send(GestureDescription.Builder().addStroke(stroke).build())
    }

    fun doubleTap(x: Float, y: Float) {
        overlay?.flyTo(x, y)
        val path = Path().apply { moveTo(x, y) }
        val s1 = GestureDescription.StrokeDescription(path, 0, 25L)
        val s2 = GestureDescription.StrokeDescription(path, 80L, 25L)
        send(GestureDescription.Builder().addStroke(s1).addStroke(s2).build())
    }

    fun longPress(x: Float, y: Float, durationMs: Long = 500L) {
        tap(x, y, durationMs)
    }

    fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 180L) {
        overlay?.drag(startX, startY, endX, endY, durationMs)
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        send(GestureDescription.Builder().addStroke(stroke).build())
    }

    fun typeText(text: String): Boolean {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val result = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        focused.recycle()
        return result
    }

    private fun global(action: Int, name: String, xShare: Float, yShare: Float) {
        val m = resources.displayMetrics
        overlay?.flyTo(m.widthPixels * xShare, m.heightPixels * yShare)
        overlay?.caption(name)
        performGlobalAction(action)
    }

    fun goHome() { global(GLOBAL_ACTION_HOME, "Home", 0.5f, 0.98f) }
    fun goBack() { global(GLOBAL_ACTION_BACK, "Back", 0.8f, 0.98f) }
    fun openRecents() { global(GLOBAL_ACTION_RECENTS, "Switching apps", 0.2f, 0.98f) }
    fun openNotifications() { global(GLOBAL_ACTION_NOTIFICATIONS, "Notifications", 0.3f, 0.02f) }
    fun openQuickSettings() { global(GLOBAL_ACTION_QUICK_SETTINGS, "Quick settings", 0.8f, 0.02f) }
}
