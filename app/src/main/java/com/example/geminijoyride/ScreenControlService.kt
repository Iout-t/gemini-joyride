package com.example.geminijoyride

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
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

    private fun send(gesture: GestureDescription, ms: Long) {
        val run = { dispatchGesture(gesture, null, null); Unit }
        overlay?.passThrough(ms, run) ?: run()
    }

    fun tap(x: Float, y: Float, durationMs: Long = 25L) {
        overlay?.flyTo(x, y)
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        send(GestureDescription.Builder().addStroke(stroke).build(), durationMs)
    }

    fun doubleTap(x: Float, y: Float) {
        overlay?.flyTo(x, y)
        val path = Path().apply { moveTo(x, y) }
        val s1 = GestureDescription.StrokeDescription(path, 0, 25L)
        val s2 = GestureDescription.StrokeDescription(path, 80L, 25L)
        send(GestureDescription.Builder().addStroke(s1).addStroke(s2).build(), 110L)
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
        send(GestureDescription.Builder().addStroke(stroke).build(), durationMs)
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
