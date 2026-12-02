package dev.cliui.notify

import android.service.notification.StatusBarNotification
import dev.cliui.core.Tone
import dev.cliui.term.Hub

/**
 * Only what WhatsApp allows: reply through its own notification, answer / decline its call notification,
 * open its chat screen. No automation, no other client.
 */
object WhatsApp {
    var ringingCall: StatusBarNotification? = null
    fun ringing(sbn: StatusBarNotification, who: String) {
        ringingCall = sbn
        val i = Hub.wins.indexOfFirst { it.name == "call" }.let { if (it >= 0) it else { Hub.wins += dev.cliui.term.Win("call", "[call]> "); Hub.wins.lastIndex } }
        Hub.focus(i); Hub.print("*** WhatsApp call: $who ***   ans | rej", Tone.WARN)
    }
    fun chats() = NotifListener.instance?.activeNotifications?.filter { it.packageName == "com.whatsapp" && it.notification.actions?.any { a -> a.remoteInputs?.isNotEmpty() == true } == true }.orEmpty()
}
