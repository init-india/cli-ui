package dev.cliui.phone

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import android.telephony.SmsManager
import dev.cliui.App
import dev.cliui.notify.Alerts

/** SMS store = the system Telephony provider. As the default SMS app we write received messages ourselves. */
object Sms {
    data class M(val id: Long, val address: String, val body: String, val date: Long, val incoming: Boolean, val read: Boolean) {
        val who: String get() = Contacts.nameFor(address) ?: address
    }

    fun all(limit: Int = 2000): List<M> = runCatching {
        App.instance.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ), null, null, "${Telephony.Sms.DATE} DESC")?.use { c ->
            buildList { while (c.moveToNext() && size < limit) add(M(c.getLong(0), c.getString(1) ?: "?", c.getString(2) ?: "", c.getLong(3), c.getInt(4) == Telephony.Sms.MESSAGE_TYPE_INBOX, c.getInt(5) == 1)) }
        }
    }.getOrNull().orEmpty()

    fun send(number: String, text: String) {
        val sm = App.instance.getSystemService(SmsManager::class.java)
        val parts = sm.divideMessage(text)
        if (parts.size > 1) sm.sendMultipartTextMessage(number, null, parts, null, null) else sm.sendTextMessage(number, null, text, null, null)
        App.instance.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, ContentValues().apply { put(Telephony.Sms.ADDRESS, number); put(Telephony.Sms.BODY, text); put(Telephony.Sms.DATE, System.currentTimeMillis()); put(Telephony.Sms.READ, 1) })
    }

    fun delete(ids: List<Long>) = ids.sumOf { App.instance.contentResolver.delete(Telephony.Sms.CONTENT_URI, "${Telephony.Sms._ID}=?", arrayOf(it.toString())) }
    fun markRead(address: String) = App.instance.contentResolver.update(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply { put(Telephony.Sms.READ, 1) }, "${Telephony.Sms.ADDRESS}=? AND ${Telephony.Sms.READ}=0", arrayOf(address))
}

/** SMS_DELIVER: only the default SMS app gets it, and must store the message. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Telephony.Sms.Intents.getMessagesFromIntent(i).groupBy { it.originatingAddress ?: "?" }.forEach { (from, parts) ->
            val body = parts.joinToString("") { it.messageBody ?: "" }
            c.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply { put(Telephony.Sms.ADDRESS, from); put(Telephony.Sms.BODY, body); put(Telephony.Sms.DATE, System.currentTimeMillis()); put(Telephony.Sms.READ, 0) })
            Alerts.add(Alerts.Kind.ALERT, "Messages", Contacts.nameFor(from) ?: from, body)
        }
    }
}

/** MMS download is left to the carrier service; we record that one arrived. */
class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { Alerts.add(Alerts.Kind.ALERT, "Messages", "MMS", "picture message received") }
}

/** "Reply with a message" from the incoming-call screen. */
class HeadlessSmsSendService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val to = i?.data?.schemeSpecificPart; val text = i?.getStringExtra(Intent.EXTRA_TEXT)
        if (!to.isNullOrBlank() && !text.isNullOrBlank()) Sms.send(to, text)
        stopSelf(id); return START_NOT_STICKY
    }
}
