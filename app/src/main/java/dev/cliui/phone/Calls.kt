package dev.cliui.phone

import android.os.SystemClock
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import dev.cliui.core.Tone
import dev.cliui.term.Hub

/**
 * We are the default Phone app, so Android hands every call to this InCallService.
 * Ringing takes over the call window (priority 1); what the user was typing waits in its own window.
 */
class CallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call); Calls.service = this
        val c = Calls.Entry(call); Calls.list += c
        call.registerCallback(object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                if (state == Call.STATE_ACTIVE && c.start == 0L) c.start = SystemClock.elapsedRealtime()
                if (state == Call.STATE_DISCONNECTED) { Calls.list.remove(c); Calls.ended(c) }
                Hub.onChange?.invoke()
            }
        })
        if (call.details.state == Call.STATE_RINGING || call.state == Call.STATE_RINGING) Calls.ringing(c)
        else Hub.printTo("call", "dialing ${c.name}…", Tone.DIM)
    }
    override fun onCallRemoved(call: Call) { super.onCallRemoved(call); Calls.list.removeAll { it.call == call } }
    override fun onCallAudioStateChanged(s: CallAudioState) { Calls.audio = s }
}

object Calls {
    class Entry(val call: Call) {
        var start = 0L
        val number: String get() = call.details.handle?.schemeSpecificPart ?: "unknown"
        val name: String get() = call.details.contactDisplayName ?: Contacts.nameFor(number) ?: number
        fun elapsed(): String { if (start == 0L) return stateName(); val s = (SystemClock.elapsedRealtime() - start) / 1000; return "%d:%02d".format(s / 60, s % 60) }
        fun stateName() = when (call.state) { Call.STATE_RINGING -> "ringing"; Call.STATE_DIALING, Call.STATE_CONNECTING -> "dialing"; Call.STATE_HOLDING -> "on hold"; Call.STATE_ACTIVE -> "on line"; else -> "…" }
    }
    var service: CallService? = null
    val list = mutableListOf<Entry>()
    var audio: CallAudioState? = null

    fun active() = list.filter { it.call.state != Call.STATE_DISCONNECTED }
    fun ringingCall() = list.firstOrNull { it.call.state == Call.STATE_RINGING }
    fun find(q: String?) = if (q.isNullOrBlank()) active().firstOrNull { it.call.state == Call.STATE_ACTIVE } ?: active().firstOrNull() else active().firstOrNull { it.name.contains(q, true) || it.number.endsWith(q) }

    fun ringing(c: Entry) {
        val i = Hub.wins.indexOfFirst { it.name == "call" }.let { if (it >= 0) it else { Hub.wins += dev.cliui.term.Win("call", "[call]> "); Hub.wins.lastIndex } }
        Hub.focus(i)
        val waiting = active().any { it.call.state == Call.STATE_ACTIVE }
        Hub.print("*** Incoming call: ${c.name} ***   ans | rej${if (waiting) "   (call waiting — ans puts the other on hold)" else ""}", Tone.WARN)
        Hub.print("  ${CallLog.summaryFor(c.number)}", Tone.DIM)
    }

    fun ended(c: Entry) {
        val missed = c.start == 0L && c.call.details.callDirection == Call.Details.DIRECTION_INCOMING
        val sum = CallLog.summaryFor(c.number)
        if (missed) {
            Hub.feed("☎ missed call · ${c.name} · $sum · call ${c.name.split(' ')[0].lowercase()} to call back", Tone.WARN)
            dev.cliui.notify.Alerts.addMissed(c.name)
            if (active().isEmpty()) Hub.wins.indexOfFirst { it.name == "call" }.takeIf { it > 0 }?.let { Hub.close(it) }
        } else Hub.printTo("call", "call ended · ${c.name} · ${c.elapsed()} · $sum · Enter or exit goes back", Tone.DIM)
    }

    fun answer(c: Entry) { active().filter { it != c && it.call.state == Call.STATE_ACTIVE }.forEach { it.call.hold() }; c.call.answer(VideoProfile.STATE_AUDIO_ONLY) }
    fun mute(on: Boolean) = service?.setMuted(on)
    fun speaker(on: Boolean) = service?.setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE)
}
