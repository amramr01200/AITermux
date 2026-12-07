package com.aitermux

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Lets the assistant read the visible screen and perform taps / typing / scrolling / global actions on your request. */
class AssistService : AccessibilityService() {
    private val nodes = ArrayList<AccessibilityNodeInfo>()

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }

    fun pkg(): String = rootInActiveWindow?.packageName?.toString() ?: ""

    /** Banking / wallet / password apps are never read or controlled. */
    fun blocked(): Boolean {
        val p = pkg()
        val extra = (Store.tokens["agent_block"] ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return (BLOCK + extra).any { p.contains(it, true) }
    }

    /** Text description of the visible, interesting nodes (password fields are skipped). */
    fun dump(): String {
        val root = rootInActiveWindow ?: return ""
        nodes.clear()
        val sb = StringBuilder("app: " + root.packageName + "\n")
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || nodes.size >= 150) return
            val txt = if (n.isPassword) "" else (n.text?.toString() ?: "")
            val desc = n.contentDescription?.toString() ?: ""
            if (n.isVisibleToUser && (txt.isNotBlank() || desc.isNotBlank() || n.isClickable || n.isEditable || n.isScrollable)) {
                val r = Rect(); n.getBoundsInScreen(r)
                nodes.add(n)
                sb.append(nodes.size - 1).append("| ").append(n.className?.toString()?.substringAfterLast('.') ?: "")
                    .append(" | ").append(txt.take(80).replace('\n', ' ')).append(" | ").append(desc.take(60).replace('\n', ' '))
                if (n.isClickable) sb.append(" | click")
                if (n.isEditable) sb.append(" | edit")
                if (n.isScrollable) sb.append(" | scroll")
                sb.append('\n')
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return sb.toString()
    }

    fun labelOf(i: Int): String { val n = nodes.getOrNull(i) ?: return ""; return (n.text?.toString() ?: "") + " " + (n.contentDescription?.toString() ?: "") }

    fun tap(x: Float, y: Float): Boolean {
        val p = Path().apply { moveTo(x, y) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null)
    }

    fun clickIndex(i: Int): Boolean {
        val n = nodes.getOrNull(i) ?: return false
        var c: AccessibilityNodeInfo? = n
        while (c != null) { if (c.isClickable && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; c = c.parent }
        val r = Rect(); n.getBoundsInScreen(r)
        return tap(r.centerX().toFloat(), r.centerY().toFloat())
    }

    fun typeIndex(i: Int, text: String): Boolean {
        val n = nodes.getOrNull(i) ?: return false
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val b = Bundle(); b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    fun scroll(forward: Boolean): Boolean =
        nodes.firstOrNull { it.isScrollable }?.performAction(if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) ?: false

    fun global(name: String): Boolean = performGlobalAction(when (name) {
        "back" -> GLOBAL_ACTION_BACK; "home" -> GLOBAL_ACTION_HOME; "recents" -> GLOBAL_ACTION_RECENTS; else -> GLOBAL_ACTION_NOTIFICATIONS
    })

    companion object {
        @Volatile var instance: AssistService? = null
        val BLOCK = listOf("bank", "wallet", "paypal", "vault", "authenticator", "keepass", "bitwarden", "lastpass", "1password", "passwords", "payments")
    }
}
