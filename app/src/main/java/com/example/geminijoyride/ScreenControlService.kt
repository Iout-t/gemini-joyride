package com.example.geminijoyride

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.content.Intent
import android.content.ActivityNotFoundException
import android.net.Uri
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
        // Only note the time, so we know when the screen has stopped changing
        lastChange = SystemClock.uptimeMillis()
    }

    @Volatile var lastChange = 0L
        private set
    @Volatile var signature = ""
        private set

    fun openApp(name: String, exact: Boolean = false): Boolean {
        val wanted = name.trim().lowercase()
        if (wanted.isEmpty()) return false
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(packageManager).toString().lowercase() to it.activityInfo.packageName }
        val match = apps.firstOrNull { it.first == wanted }
            ?: apps.takeUnless { exact }?.firstOrNull { it.first.startsWith(wanted) }
            ?: apps.takeUnless { exact }?.firstOrNull { it.first.contains(wanted) }
            ?: return false
        val intent = packageManager.getLaunchIntentForPackage(match.second) ?: return false
        overlay?.caption("Opening $name")
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    // Tap by the words on a control, so the model need not read the screen first
    @Synchronized
    fun tapText(text: String): Boolean {
        val wanted = text.trim().lowercase()
        if (wanted.isEmpty()) return false
        val m = resources.displayMetrics
        describeScreen(m.widthPixels, m.heightPixels)
        val labels = elements.entries.map { it.key to labelOf(it.value).trim().lowercase() }
        val matches = labels.filter { it.second == wanted }
            .ifEmpty { labels.filter { it.second.contains(wanted) } }
        // With several matches, let the model choose by id
        val id = matches.singleOrNull()?.first ?: return false
        return tapElement(id)
    }

    // Open a search directly instead of tapping through the app
    fun search(site: String, query: String): Boolean {
        val base = when (site.lowercase()) {
            "youtube" -> "https://www.youtube.com/results?search_query="
            "maps" -> "https://www.google.com/maps/search/?api=1&query="
            "google" -> "https://www.google.com/search?q="
            else -> return false
        }
        if (query.isBlank()) return false
        overlay?.caption("Searching $query")
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(base + Uri.encode(query)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    // The keyboard's search / send / enter key
    fun pressEnter(): Boolean {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return try {
            focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        } finally {
            focused.recycle()
        }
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
        val root = rootInActiveWindow ?: return "".also { signature = "" }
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
        // The same screen gives the same signature, whatever the ids are
        signature = out.lines().joinToString("\n") { it.substringAfter(' ') }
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

    // A guessed point that lands on or just beside a listed button goes to that button
    @Synchronized
    fun tapNear(x: Float, y: Float) {
        val m = resources.displayMetrics
        val reach = 28 * m.density
        val screenArea = m.widthPixels.toLong() * m.heightPixels
        val target = elements.values
            .filter { (it.isClickable || it.isEditable || it.isCheckable) && it.refresh() && it.isVisibleToUser }
            .map { node -> Rect().also { node.getBoundsInScreen(it) } }
            // Large containers are not buttons
            .filter { !it.isEmpty && it.width().toLong() * it.height() < screenArea / 3 }
            .map { r ->
                val dx = maxOf(r.left - x, 0f, x - r.right)
                val dy = maxOf(r.top - y, 0f, y - r.bottom)
                r to dx * dx + dy * dy
            }
            .filter { it.second <= reach * reach }
            // Closest first; among overlapping ones the smallest wins
            .minWithOrNull(compareBy({ it.second }, { it.first.width().toLong() * it.first.height() }))
            ?.first
        if (target == null) tap(x, y) else tap(target.exactCenterX(), target.exactCenterY())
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

    fun typeText(text: String, id: Int = -1): Boolean {
        val fromMap = id >= 0
        val focused = (if (fromMap) synchronized(this) { elements[id] }?.takeIf { it.refresh() && it.isEditable }
            else rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)) ?: return false
        if (id >= 0) focused.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return try {
            focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } finally {
            if (!fromMap) focused.recycle()
        }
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
