package dev.cliui.notify

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dev.cliui.App
import dev.cliui.core.Tone
import dev.cliui.term.Hub
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Three kinds of events:
 *   SYSTEM / SECURITY → the live feed on home (time first) and a short float elsewhere
 *   ALERT  (calls, SMS, WhatsApp, Gmail) → silent: a symbol + count in the top bar; `alerts` lists them
 *   NOTIF  (every other app) → silent: 🔔 count; `n` lists them
 * Nothing is read out of messages to make suggestions.
 */
object Alerts {
    enum class Kind { ALERT, NOTIF, SYSTEM, SECURITY }
    data class A(val kind: Kind, val app: String, val title: String, val text: String, val time: Long = System.currentTimeMillis(), val key: String? = null, val seen: Boolean = false)
    val items = mutableListOf<A>()
    private var lastCheck = System.currentTimeMillis()
    private val ALERT_APPS = setOf("Phone", "Messages", "WhatsApp", "Gmail")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    @Synchronized fun add(kind: Kind, app: String, title: String, text: String, key: String? = null) {
        items.removeAll { key != null && it.key == key }
        items += A(kind, app, title, text, key = key)
        while (items.size > 300) items.removeAt(0)
        when (kind) {
            Kind.SYSTEM -> Hub.feed("[sys] $title${if (text.isNotEmpty()) " · $text" else ""}")
            Kind.SECURITY -> Hub.feed("[sec] $title · $text", Tone.ERROR)
            else -> Unit
        }
        Hub.onChange?.invoke()
    }
    fun addMissed(name: String) = add(Kind.ALERT, "Phone", name, "missed call")
    fun kindFor(app: String) = if (app in ALERT_APPS) Kind.ALERT else Kind.NOTIF

    @Synchronized fun clear(alerts: Boolean) { items.removeAll { it.kind == if (alerts) Kind.ALERT else Kind.NOTIF } }

    /** ☎2 ✉7 wa3 @1 🔔2 for the top bar. */
    @Synchronized fun symbols(): String {
        val a = items.filter { it.kind == Kind.ALERT }
        return listOf("Phone" to "☎", "Messages" to "✉", "WhatsApp" to "wa", "Gmail" to "@").mapNotNull { (app, s) -> a.count { it.app == app }.takeIf { it > 0 }?.let { "$s$it" } }
            .plus(items.count { it.kind == Kind.NOTIF }.takeIf { it > 0 }?.let { "🔔$it" }).filterNotNull().joinToString(" ")
    }

    /** bash's "You have mail": one line before the prompt after a command, never a pop-up. */
    @Synchronized fun mailcheck() {
        if (Hub.w().name == "call") return
        val fresh = items.filter { it.time > lastCheck && it.kind in setOf(Kind.ALERT, Kind.NOTIF) }; lastCheck = System.currentTimeMillis()
        if (fresh.isEmpty()) return
        val parts = fresh.groupBy { when (it.app) { "Phone" -> "missed call"; "Messages" -> "SMS"; "WhatsApp" -> "WhatsApp message"; "Gmail" -> "mail"; else -> "notification" } }.map { (k, v) -> "${v.size} new $k${if (v.size > 1 && k != "SMS") "s" else ""}" }
        Hub.print("You have ${parts.joinToString(", ")}.  (${if (fresh.any { it.app == "Phone" }) "missed · " else ""}alerts · n)", Tone.WARN)
    }

    fun time(t: Long): String = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalTime().format(HM)
}

/** We see notifications (user grants Notification access in setup). Replies go through each app's own RemoteInput. */
class NotifListener : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val n = sbn.notification; val ex = n.extras
        val app = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (sbn.packageName == "com.whatsapp" && n.category == Notification.CATEGORY_CALL) { WhatsApp.ringing(sbn, title); return }
        if (sbn.packageName in SMS_GMAIL_OWN) return  // our own SMS store / mail already counted
        Alerts.add(Alerts.kindFor(app), app, title, text, sbn.key)
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification) { synchronized(Alerts) { Alerts.items.removeAll { it.key == sbn.key } } }

    companion object {
        var instance: NotifListener? = null
        private val SMS_GMAIL_OWN = setOf("com.google.android.apps.messaging")
        fun find(key: String?) = instance?.activeNotifications?.firstOrNull { it.key == key }

        /** Reply through the app's own notification (what smartwatches do). */
        fun reply(sbn: StatusBarNotification, text: String): Boolean {
            val a = sbn.notification.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true } ?: return false
            val i = Intent(); val b = Bundle(); a.remoteInputs.forEach { b.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(a.remoteInputs, i, b)
            return runCatching { a.actionIntent.send(App.instance, 0, i); true }.getOrDefault(false)
        }
        fun press(sbn: StatusBarNotification, vararg words: String): Boolean {
            val a = sbn.notification.actions?.firstOrNull { act -> words.any { act.title?.toString()?.contains(it, true) == true } } ?: return false
            return runCatching { a.actionIntent.send(); true }.getOrElse { e -> e is PendingIntent.CanceledException && false }
        }
    }
}
