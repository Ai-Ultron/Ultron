package com.ultron.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class UltronAccessibility : AccessibilityService() {
    companion object {
        @Volatile var instance: UltronAccessibility? = null
    }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun pressButton(b: String): String {
        val action = when (b.lowercase()) {
            "home" -> GLOBAL_ACTION_HOME
            "back" -> GLOBAL_ACTION_BACK
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            else -> return "Unknown button."
        }
        return if (performGlobalAction(action)) "Pressed $b." else "Could not press $b."
    }

    fun readScreen(max: Int = 2500): String {
        val root = rootInActiveWindow ?: return "Screen is not readable right now."
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || sb.length > max) return
            val t = n.text?.toString() ?: n.contentDescription?.toString()
            if (!t.isNullOrBlank()) sb.append(if (n.isClickable) "[tap] " else "").append(t.take(80)).append('\n')
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return "App: ${root.packageName}\n$sb"
    }

    fun tapText(text: String): String {
        val root = rootInActiveWindow ?: return "Screen is not readable right now."
        for (n in root.findAccessibilityNodeInfosByText(text)) {
            var x: AccessibilityNodeInfo? = n
            while (x != null && !x.isClickable) x = x.parent
            if (x != null && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "Tapped \"$text\"."
        }
        return "Could not find \"$text\" on screen."
    }

    fun typeText(text: String): String {
        val root = rootInActiveWindow ?: return "Screen is not readable right now."
        var f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (f == null) {
            f = findEditable(root)
            f?.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        }
        if (f == null) return "No text field found on screen."
        val args = Bundle().putCharSequenceCompat(text)
        return if (f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) "Typed." else "Could not type."
    }

    private fun findEditable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isEditable) return n
        for (i in 0 until n.childCount) findEditable(n.getChild(i))?.let { return it }
        return null
    }

    private fun Bundle.putCharSequenceCompat(t: String): Bundle {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t)
        return this
    }

    fun scroll(forward: Boolean): String {
        val root = rootInActiveWindow ?: return "Screen is not readable right now."
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.isScrollable) return n
            for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
            return null
        }
        val s = find(root) ?: return "Nothing scrollable here."
        val act = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return if (s.performAction(act)) "Scrolled." else "Could not scroll."
    }
}
