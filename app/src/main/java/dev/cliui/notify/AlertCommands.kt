package dev.cliui.notify

import android.content.Intent
import dev.cliui.App
import dev.cliui.core.Args
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.Tone
import dev.cliui.phone.Compose
import dev.cliui.term.Hub

object AlertCommands {
    private fun show(c: Ctx, kind: Alerts.Kind, empty: String): Int {
        val l = synchronized(Alerts) { Alerts.items.filter { it.kind == kind } }
        if (l.isEmpty()) return 0.also { c.dim(empty) }
        l.forEachIndexed { i, a -> c.out("${(i + 1).toString().padStart(2)} ${Alerts.time(a.time)} ${a.app} · ${a.title}${if (a.text.isNotEmpty()) ": " + a.text else ""}") }
        return 0
    }

    fun register(r: Registry, app: App) {
        r.add(
            Simple("alerts", "phone alerts: missed calls, SMS, WhatsApp, Gmail", "alerts · clear alerts") { _, c -> show(c, Alerts.Kind.ALERT, "no phone alerts") },
            Simple("n", "other apps' notifications", "n · n <k> opens it · nr <k> reply · nc <k> dismiss · clear n", aliases = listOf("notifications")) { a, c ->
                val k = a.firstOrNull()?.toIntOrNull() ?: return@Simple show(c, Alerts.Kind.NOTIF, "no notifications")
                val x = Alerts.items.filter { it.kind == Alerts.Kind.NOTIF }.getOrNull(k - 1) ?: return@Simple 1
                NotifListener.find(x.key)?.notification?.contentIntent?.send(); 0
            },
            Simple("nr", "reply to a notification (apps that allow replies)", "nr <k> [text]") { a, c ->
                val x = Alerts.items.getOrNull((a.firstOrNull()?.toIntOrNull() ?: 0) - 1) ?: return@Simple 1
                val sbn = NotifListener.find(x.key) ?: return@Simple 1.also { c.err("that notification is gone") }
                val t = a.drop(1).joinToString(" ").ifBlank { Compose.write(c).let { r -> if (r.act != Compose.Act.SEND) return@Simple 1; r.body } }
                if (NotifListener.reply(sbn, t)) 0.also { c.ok("✓ replied through ${x.app}'s notification") } else 1.also { c.err("${x.app} does not offer a reply") }
            },
            Simple("nc", "dismiss notifications", "nc <k> · nc all") { a, c -> if (a.firstOrNull() == "all") NotifListener.instance?.cancelAllNotifications() else Alerts.items.getOrNull((a.firstOrNull()?.toIntOrNull() ?: 0) - 1)?.key?.let { NotifListener.instance?.cancelNotification(it) }; 0 },
            Simple("log", "the home feed (like journalctl)", "log [-n N] [-p sys|sec|alert|notif]", aliases = listOf("journalctl")) { a, c ->
                val o = Args(a); val p = o.str("p")
                synchronized(Alerts) { Alerts.items.filter { p == null || it.kind.name.lowercase().startsWith(p) || (p == "sec" && it.kind == Alerts.Kind.SECURITY) }.takeLast(o.int(30, "n")) }
                    .forEach { x -> c.out("${Alerts.time(x.time)} ${x.kind.name.lowercase().take(5).padEnd(5)} ${x.app}: ${x.title} ${x.text}", if (x.kind == Alerts.Kind.SECURITY) Tone.ERROR else Tone.NORMAL) }
                0
            },
            Simple("dmesg", "system events, and the last crash if cli-ui stopped") { _, c ->
                c.exec("log -p sys")
                dev.cliui.App.instance.crashLog().takeIf { it.exists() }?.readLines()?.let { l -> val last = l.indexOfLast { it.startsWith("--- ") }; if (last >= 0) { c.out("last crash:", dev.cliui.core.Tone.WARN); l.drop(last).take(12).forEach { c.out(it) } } }
                0
            },
            Simple("notify-send", "post a line to the home feed", "notify-send <text>") { a, _ -> Alerts.add(Alerts.Kind.SYSTEM, "you", a.filterNot { it.startsWith("-") }.joinToString(" "), ""); 0 },
            Simple("wa", "WhatsApp: chats from its notifications, reply, answer calls", "wa · wa <n|name> · [wa]> r <n> [text] · ans / rej for a ringing WhatsApp call\n  WhatsApp allows replies only through its own notification.", aliases = listOf("whatsapp"), window = "wa") { a, c ->
                val chats = WhatsApp.chats()
                when {
                    a.firstOrNull() == "r" || a.firstOrNull() == "reply" -> {
                        val sbn = chats.getOrNull((a.getOrNull(1)?.toIntOrNull() ?: 1) - 1) ?: return@Simple 1.also { c.err("no WhatsApp notification to reply to — WhatsApp does not allow other apps to send by themselves; type whatsapp-app to open it") }
                        val t = a.drop(2).joinToString(" ").ifBlank { Compose.write(c).let { r -> if (r.act != Compose.Act.SEND) return@Simple 1; r.body } }
                        if (NotifListener.reply(sbn, t)) 0.also { c.ok("✓ sent through WhatsApp's own notification reply") } else 1
                    }
                    else -> { if (chats.isEmpty()) c.dim("no WhatsApp messages waiting"); chats.forEachIndexed { i, s -> c.out("${i + 1}  ${s.notification.extras.getCharSequence("android.title")}: ${s.notification.extras.getCharSequence("android.text")}") }; 0 }
                }
            },
        )
        // ans / rej also work for a ringing WhatsApp call
        val ans = r.find("ans")!!; val rej = r.find("rej")!!
        r.add(Simple("ans", ans.summary, aliases = listOf("answer"), window = "call") { a, c -> WhatsApp.ringingCall?.let { if (NotifListener.press(it, "answer", "accept")) { WhatsApp.ringingCall = null; c.ok("WhatsApp call answered"); return@Simple 0 } }; ans.run(a, c) })
        r.add(Simple("rej", rej.summary, aliases = listOf("reject"), window = "call") { a, c -> WhatsApp.ringingCall?.let { if (NotifListener.press(it, "decline", "reject")) { WhatsApp.ringingCall = null; c.out("WhatsApp call declined"); return@Simple 0 } }; rej.run(a, c) })
    }
}
