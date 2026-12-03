package dev.cliui.phone

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.telecom.Call
import android.telecom.TelecomManager
import dev.cliui.App
import dev.cliui.core.Args
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.SubCommand
import dev.cliui.core.Tone
import dev.cliui.sys.Perms

object PhoneCommands {
    private fun names() = Contacts.all().map { it.name.split(' ')[0].lowercase() }.distinct()

    /** Pick one contact; asks when several match. */
    suspend fun pick(c: Ctx, q: String): Contacts.C? {
        val l = Contacts.find(q)
        if (l.size <= 1) return l.firstOrNull()
        l.take(9).forEachIndexed { i, x -> c.out("  ${i + 1}) ${x.name}  ${x.phones.firstOrNull() ?: ""}") }
        return l.getOrNull((c.ask("which #: ", (1..minOf(9, l.size)).map { "$it" }).toIntOrNull() ?: 0) - 1)
    }
    private suspend fun numberFor(c: Ctx, q: String): Pair<String, String>? {
        if (Regex("""^\+?[\d\s()-]{3,}$""").matches(q)) return q.filter { it.isDigit() || it == '+' } to (Contacts.nameFor(q) ?: q)
        val x = pick(c, q) ?: return null
        return (x.phones.firstOrNull() ?: return null) to x.name
    }

    val sms = object : SubCommand() {
        override val name = "sms"; override val window = "sms"
        override val summary = "text messages: list, read, send, delete"
        override val help = """Usage: sms [ls|send|rm|drafts] …
  sms                     conversations
  sms <name>              open a chat
  sms ls [-u] [-n N] [name]   list messages (-u unread only)
  sms send <name> [text]  send; no text = write it (end with . or CTRL+D)
  echo "hi" | sms send mom    send from a pipe
  sms rm <id…>            delete (y/N + fingerprint)
  sms drafts              finish a draft
Files: ~/sms/<name>   e.g. tail -5 ~/sms/amit · grep -ri otp ~/sms"""
        override val subs: Map<String, suspend (List<String>, Ctx) -> Int> = mapOf(
            "ls" to { a, c ->
                if (!Perms.need(c, "sms", Manifest.permission.READ_SMS)) 1 else {
                    val o = Args(a); var l = Sms.all().reversed()
                    if (o.has("u")) l = l.filter { it.incoming && !it.read }
                    o.positional.firstOrNull()?.let { q -> l = l.filter { it.who.contains(q, true) || it.address.endsWith(q) } }
                    l.takeLast(o.int(if (c.piped) Int.MAX_VALUE else 40, "n")).forEach { m -> c.out("${m.id.toString().padStart(5)} ${CallLog.fmt(m.date)} ${if (m.incoming) "<" else ">"} ${m.who.take(16).padEnd(16)} ${m.body.replace('\n', ' ')}", if (m.incoming && !m.read) Tone.WARN else Tone.NORMAL) }
                    if (l.isEmpty()) c.dim(if (o.has("u")) "no unread SMS" else "no messages"); 0
                }
            },
            "send" to { a, c ->
                val who = a.firstOrNull() ?: return@to 2.also { c.err("sms send <name|number> [text]") }
                if (!Perms.need(c, "sms", Manifest.permission.SEND_SMS)) return@to 1
                val (num, name) = numberFor(c, who) ?: return@to 1.also { c.err("sms: no contact or number '$who'") }
                var text = a.drop(1).joinToString(" ").ifBlank { c.stdin.joinToString("\n") }
                if (text.isBlank()) {
                    c.out("to $name <$num>", Tone.ACCENT)
                    val r = Compose.write(c)
                    when (r.act) { Compose.Act.CANCEL -> return@to 1.also { c.dim("cancelled") }; Compose.Act.DRAFT -> { App.instance.store.put("smsdrafts", App.instance.store.nextId("smsdrafts").toString(), "$num\u0000${r.body}"); c.out("saved as draft · sms drafts", Tone.WARN); return@to 0 }; else -> text = r.body }
                }
                Sms.send(num, text); c.ok("sms: sent to $name (${text.length} chars)"); 0
            },
            "rm" to { a, c ->
                val ids = a.flatMap { it.split(',') }.mapNotNull { it.trim().toLongOrNull() }
                if (ids.isEmpty()) return@to 2.also { c.err("sms rm <id…> — ids from sms ls") }
                if (!c.confirm("rm: remove ${ids.size} message(s)?") || !c.authenticate("delete", "Delete ${ids.size} SMS")) return@to 1
                c.ok("removed ${Sms.delete(ids)} message(s)"); 0
            },
            "drafts" to { _, c ->
                val d = App.instance.store.map("smsdrafts"); if (d.isEmpty()) return@to 0.also { c.dim("no SMS drafts") }
                d.entries.forEachIndexed { i, (_, v) -> val (n, t) = v.split('\u0000'); c.out("  ${i + 1}  ${Contacts.nameFor(n) ?: n} · ${t.take(40)}") }
                val e = d.entries.toList().getOrNull((c.ask("# to send · Enter closes: ").toIntOrNull() ?: 0) - 1) ?: return@to 0
                val (n, t) = e.value.split('\u0000'); App.instance.store.remove("smsdrafts", e.key); c.exec("sms send ${dev.cliui.core.Lexer.quote(n)} ${dev.cliui.core.Lexer.quote(t)}")
            },
        )
        override suspend fun fallback(args: List<String>, ctx: Ctx): Int {   // sms <name>: the chat
            val q = args.joinToString(" "); val x = Contacts.find(q).firstOrNull()
            val l = Sms.all().filter { m -> if (x != null) x.phones.any { p -> p.filter { it.isDigit() }.takeLast(9).let { t -> t.isNotEmpty() && m.address.filter { it.isDigit() }.endsWith(t) } } else m.address.contains(q) }.reversed()
            if (l.isEmpty()) return 1.also { ctx.err("no messages with $q") }
            l.takeLast(20).forEach { m -> ctx.out("${CallLog.fmt(m.date)} ${if (m.incoming) "↙" else "↗"} ${m.body}", if (m.incoming) Tone.NORMAL else Tone.ACCENT) }
            Sms.markRead(l.last().address); ctx.dim("sms send ${x?.name?.split(' ')?.get(0)?.lowercase() ?: q} to reply")
            return 0
        }
        override fun complete(args: List<String>) = if (args.size <= 1) (subs.keys + "--help" + names()).toList() else if (args[0] in setOf("send", "ls")) names() + listOf("-u", "-n") else emptyList()
        override suspend fun run(args: List<String>, ctx: Ctx): Int {
            if (args.isEmpty()) { if (!Perms.need(ctx, "sms", Manifest.permission.READ_SMS)) return 1; Sms.all().groupBy { it.who }.entries.take(20).forEachIndexed { i, (w, l) -> val u = l.count { it.incoming && !it.read }; ctx.out("${(i + 1).toString().padStart(2)} ${CallLog.fmt(l.first().date)} ${w.take(16).padEnd(16)} ${if (u > 0) "($u new) " else ""}${l.first().body.replace('\n', ' ').take(40)}", if (u > 0) Tone.WARN else Tone.NORMAL) }; ctx.dim("sms <name> opens a chat · ls -u · send <name> · help"); return 0 }
            return super.run(args, ctx)
        }
    }

    val call = object : SubCommand() {
        override val name = "call"; override val window = "call"
        override val summary = "phone calls: dial, call log, controls"
        override val help = """Usage: call <name|number> · call ls (same as: calls)
  ans · rej · end [name|all] · hold · merge · swap · mute · speaker · keypad <digits>
  jobs shows the call window; fg call brings it back
File: ~/calls"""
        override val subs: Map<String, suspend (List<String>, Ctx) -> Int> = mapOf(
            "ls" to { a, c -> history(a, c) },
            "log" to { a, c -> history(a, c) },
            "history" to { a, c -> history(a, c) },
        )
        override suspend fun fallback(args: List<String>, ctx: Ctx): Int {
            if (!Perms.need(ctx, "call", Manifest.permission.CALL_PHONE)) return 1
            val (num, name) = numberFor(ctx, args.joinToString(" ")) ?: return 1.also { ctx.err("call: no contact or number '${args.joinToString(" ")}'") }
            ctx.out("calling $name <$num> · ${CallLog.summaryFor(num)}", Tone.ACCENT)
            App.instance.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", num, null), null); return 0
        }
        override fun complete(args: List<String>) = if (args.size <= 1) listOf("ls", "--help") + names() else listOf("-m", "-n")
        override val defaultSub = "ls"
    }

    private suspend fun history(a: List<String>, c: Ctx): Int =
        if (!Perms.need(c, "calls", Manifest.permission.READ_CALL_LOG)) 1 else CallLog.history(a, c)

    private val calls = Simple("calls", "call history: who called you and when", """Usage: calls [today|yesterday|week] [name|number] [-m] [-i] [-o] [-n N] [-v]
  calls               last 50 calls, grouped by day (newest at the bottom)
  calls -m            missed calls only (also: missed)
  calls today         today's calls · calls yesterday · calls week
  calls amit          calls with Amit · calls 98765 (part of a number)
  calls -i / -o       incoming only / outgoing only
  calls -v            show numbers too
  calls | grep missed one plain line per call for grep and awk
File: ~/calls""", aliases = listOf("callhistory"), comp = { listOf("today", "yesterday", "week", "-m", "-i", "-o", "-v", "-n") + names() }) { a, c -> history(a, c) }

    private fun ctl(name: String, summary: String, aliases: List<String> = emptyList(), f: suspend (List<String>, Ctx) -> Int) = Simple(name, summary, aliases = aliases, window = "call", body = f)

    fun register(r: Registry, app: App) {
        r.add(sms, call, calls,
            Simple("missed", "missed calls (same as calls -m)", "missed [today|name]") { a, c -> history(listOf("-m") + a, c) },
            ctl("ans", "answer the ringing call (others go on hold)", listOf("answer")) { _, c -> Calls.ringingCall()?.let { Calls.answer(it); c.ok("☎ ${it.name} — on the line"); 0 } ?: 1.also { c.err("ans: no ringing call") } },
            ctl("rej", "reject the ringing call", listOf("reject")) { a, c -> val x = Calls.ringingCall() ?: return@ctl 1.also { c.err("rej: no ringing call") }; x.call.reject(a.isNotEmpty(), a.joinToString(" ").ifBlank { null }); c.out("rejected ${x.name}"); 0 },
            ctl("end", "hang up (end <name> · end all)", listOf("hangup")) { a, c -> val l = if (a.firstOrNull() == "all") Calls.active() else listOfNotNull(Calls.find(a.firstOrNull())); if (l.isEmpty()) 1.also { c.err("end: no call") } else { l.forEach { it.call.disconnect() }; 0 } },
            ctl("hold", "hold / unhold the current call", listOf("unhold")) { a, c -> val x = Calls.find(a.firstOrNull()) ?: return@ctl 1.also { c.err("hold: no call") }; if (x.call.state == Call.STATE_HOLDING) x.call.unhold() else x.call.hold(); 0 },
            ctl("swap", "switch between the active and the held call") { _, c -> val l = Calls.active(); if (l.size < 2) 1.also { c.err("swap: needs two calls") } else { l.forEach { if (it.call.state == Call.STATE_ACTIVE) it.call.hold() else if (it.call.state == Call.STATE_HOLDING) it.call.unhold() }; 0 } },
            ctl("merge", "join calls into a conference", listOf("conf")) { _, c -> val l = Calls.active(); val a = l.firstOrNull { it.call.state == Call.STATE_ACTIVE } ?: return@ctl 1.also { c.err("merge: no active call") }; val other = l.firstOrNull { it != a } ?: return@ctl 1; a.call.conference(other.call); a.call.mergeConference(); c.ok("conference: ${l.joinToString { it.name }}"); 0 },
            ctl("mute", "mute / unmute the microphone", listOf("unmute")) { _, c -> val on = Calls.audio?.isMuted != true; Calls.mute(on); c.out(if (on) "muted" else "unmuted"); 0 },
            ctl("speaker", "speaker on / off") { a, c -> val on = a.firstOrNull()?.let { it == "on" } ?: (Calls.audio?.route != android.telecom.CallAudioState.ROUTE_SPEAKER); Calls.speaker(on); c.out("speaker ${if (on) "on" else "off"}"); 0 },
            ctl("keypad", "send DTMF tones", listOf("dtmf")) { a, c -> val x = Calls.find(null) ?: return@ctl 1; a.joinToString("").forEach { d -> x.call.playDtmfTone(d); kotlinx.coroutines.delay(150); x.call.stopDtmfTone() }; 0 },
            object : SubCommand() {
                override val name = "contacts"; override val aliases = listOf("contact", "abook"); override val window = "contacts"
                override val summary = "address book: list, find, add, remove"
                override val help = "Usage: contacts [ls|add|rm|<name>]\n  contacts | grep sharma\n  contacts add \"Name\" <number> [email]\nFile: ~/contacts (name⇥number⇥email)"
                override val subs: Map<String, suspend (List<String>, Ctx) -> Int> = mapOf(
                    "ls" to { a, c -> if (!Perms.need(c, "contacts", Manifest.permission.READ_CONTACTS)) 1 else { Contacts.all().filter { a.isEmpty() || it.name.contains(a.joinToString(" "), true) }.forEach { x -> c.out("${x.name.padEnd(22)} ${x.phones.joinToString(", ").padEnd(16)} ${x.emails.joinToString(", ")}") }; 0 } },
                    "add" to { a, c -> if (!Perms.need(c, "contacts", Manifest.permission.WRITE_CONTACTS)) 1 else { val n = a.getOrNull(0) ?: c.ask("name: "); val p = a.getOrNull(1) ?: c.ask("number: "); val e = a.getOrNull(2) ?: c.ask("email (Enter skips): "); Contacts.add(n, p, e); c.ok("✓ $n saved"); 0 } },
                    "rm" to { a, c -> val x = pick(c, a.joinToString(" ")) ?: return@to 1; if (!c.confirm("remove ${x.name}?") || !c.authenticate("delete", "Delete ${x.name}")) 1 else { Contacts.delete(x); c.ok("removed ${x.name}"); 0 } },
                )
                override val defaultSub = "ls"
                override suspend fun fallback(args: List<String>, ctx: Ctx) = subs.getValue("ls")(args, ctx)
            },
        )
    }
}
