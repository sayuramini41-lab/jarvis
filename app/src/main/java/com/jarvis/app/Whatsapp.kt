package com.jarvis.app

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Last WhatsApp notifications (sender, text, and the notification's reply action). */
object Inbox {
    class Msg(val sender: String, val text: String, val time: Long, val action: Notification.Action?)

    private val items = ArrayList<Msg>()

    @Volatile
    var connected = false

    @Synchronized
    fun add(m: Msg) {
        items.removeAll { it.sender == m.sender && it.text == m.text }
        items.add(m)
        while (items.size > 30) items.removeAt(0)
    }

    @Synchronized
    fun latest(n: Int): List<Msg> = items.takeLast(n).reversed()

    @Synchronized
    fun lastReplyable(): Msg? = items.lastOrNull { it.action != null }
}

/** Reads WhatsApp notifications so JARVIS can read them out and reply (needs Notification access). */
class JarvisNotificationService : NotificationListenerService() {
    private val wa = setOf("com.whatsapp", "com.whatsapp.w4b")

    override fun onListenerConnected() {
        Inbox.connected = true
    }

    override fun onListenerDisconnected() {
        Inbox.connected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val s = sbn ?: return
        if (s.packageName !in wa) return
        val n = s.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        if (title == "WhatsApp") return
        if (Regex("^\\d+ (new )?messages?").containsMatchIn(text)) return
        val action = n.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
        Inbox.add(Inbox.Msg(title, text, s.postTime, action))
    }
}

/** Set by JARVIS right before it opens a WhatsApp chat with a prefilled message. */
object AutoSend {
    @Volatile
    var armedAt = 0L

    fun arm() {
        armedAt = System.currentTimeMillis()
    }

    fun active(): Boolean = armedAt != 0L && System.currentTimeMillis() - armedAt < 25000

    fun done() {
        armedAt = 0L
    }
}

/**
 * Presses WhatsApp's Send button after JARVIS opened a chat with the message already typed.
 * It only clicks a button whose description is exactly "Send" (never the voice-message button).
 */
class JarvisAccessibilityService : AccessibilityService() {
    private var lastTry = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!AutoSend.active()) return
        val now = System.currentTimeMillis()
        if (now - lastTry < 400) return
        lastTry = now
        val root = rootInActiveWindow ?: return
        val target = findSend(root, 0) ?: return
        var n: AccessibilityNodeInfo? = target
        while (n != null && !n.isClickable) n = n.parent
        if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            AutoSend.done()
        }
    }

    private fun findSend(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 14) return null
        val d = node.contentDescription?.toString()?.trim()?.lowercase()
        if (d != null && (d == "send" || d == "යවන්න")) return node
        for (i in 0 until node.childCount) {
            val r = findSend(node.getChild(i), depth + 1)
            if (r != null) return r
        }
        return null
    }

    override fun onInterrupt() {}
}
