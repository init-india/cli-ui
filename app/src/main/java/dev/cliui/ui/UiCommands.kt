package dev.cliui.ui

import android.content.Intent
import dev.cliui.App
import dev.cliui.core.Man
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.Tone
import dev.cliui.notify.Alerts
import dev.cliui.term.Hub

/** Screen, windows, help, man, pager and editor. */
object UiCommands {
    fun register(r: Registry, app: App) {
        r.add(
            Simple("clear", "clear the window (and alerts / notifications / feed)", "clear [alerts | n | feed]\n  the top system bar and the keys never clear · cls clears only the screen") { a, c ->
                when (a.firstOrNull()) { "alerts" -> Alerts.clear(alerts = true); "n" -> Alerts.clear(alerts = false); "feed" -> Hub.wins[0].lines.clear(); null -> { Alerts.clear(true); Alerts.clear(false); Hub.clear(Hub.cur == 0) } }
                0
            },
            Simple("cls", "clear only the screen") { _, _ -> Hub.clear(false); 0 },
            Simple("exit", "close this window (home stays)", "exit · quit · q — a GUI app's window: exit force-stops the app (helper) or removes it from recents", listOf("q")) { _, c ->
                if (Hub.cur == 0) return@Simple 0
                Hub.w().gui?.let { pkg -> c.exec("am force-stop $pkg") }
                Hub.close(Hub.cur)?.let { c.err(it); 1 } ?: 0
            },
            Simple("w", "list or switch windows (same as jobs / fg)", "w [n|name]") { a, c -> if (a.isEmpty()) c.exec("jobs") else c.exec("fg ${a[0]}") },
            Simple("home", "go to the home window") { _, _ -> Hub.focus(0); 0 },
            Simple("look", "colours, font, size, wallpaper", "look bg|fg|accent <name|#hex> · look font mono|sans|serif · look size 10–18 · look wallpaper on|off · look chips off|answers|on · look keyboard plain|strict · look reset\n  chips: a row of tappable words above the prompt — off (default), answers (only for y/n questions), on (also completions)\n  keyboard: plain (default) · strict hides word suggestions on keyboards that ignore the usual flag (some keyboards then show *****)", comp = { a -> if (a.size <= 1) listOf("bg", "fg", "accent", "font", "size", "wallpaper", "chips", "keyboard", "reset") else listOf("black", "green", "amber", "white", "blue", "navy", "paper") }) { a, c ->
                val k = a.getOrNull(0) ?: return@Simple 0.also { listOf("bg", "fg", "accent", "font", "size", "wallpaper", "chips", "keyboard").forEach { k -> c.out("look.$k = ${app.store.cfg("look.$k")}") } }
                if (k == "reset") listOf("bg", "fg", "accent", "font", "size", "wallpaper", "chips", "keyboard").forEach { app.store.remove("config", "look.$it") }
                else { val v = a.getOrNull(1) ?: return@Simple 2.also { c.err("look $k <value>") }; if (k in setOf("bg", "fg", "accent")) runCatching { Look.parse(v) }.getOrElse { c.err("look: unknown colour $v"); return@Simple 1 }; app.store.put("config", "look.$k", v) }
                Hub.onChange?.invoke(); c.ok("✓ look updated (reopen the screen to apply fonts)"); 0
            },
            Simple("help", "how cli-ui works and the command for each everyday job", "help · help <word> · help all", window = "help") { a, c ->
                val q = a.joinToString(" ").lowercase()
                when {
                    q == "all" -> {
                        val shown = mutableSetOf<String>()
                        Help.GROUPS.forEach { (g, names) -> val l = names.mapNotNull { r.find(it) }.filter { shown.add(it.name) }; if (l.isNotEmpty()) { c.out(g, Tone.ACCENT); l.forEach { c.out("  ${it.name.padEnd(14)} ${it.summary}") } } }
                        r.all().filter { !it.name.startsWith("__") && it.name !in shown }.sortedBy { it.name }.takeIf { it.isNotEmpty() }?.let { l -> c.out("Other", Tone.ACCENT); l.forEach { c.out("  ${it.name.padEnd(14)} ${it.summary}") } }
                    }
                    q.isEmpty() -> Help.GUIDE.lines().forEach { l -> c.out(l, if (l.isNotEmpty() && l == l.uppercase() && l.first().isLetter()) Tone.ACCENT else Tone.NORMAL) }
                    q.toIntOrNull() != null -> Help.TOPICS.getOrNull(q.toInt() - 1)?.let { c.out(it.first, Tone.ACCENT); c.out(it.second) }
                    else -> Help.TOPICS.filter { q in (it.first + it.second).lowercase() }.ifEmpty { null }?.forEach { c.out(it.first, Tone.ACCENT); c.out(it.second) } ?: (r.find(q)?.let { c.exec("$q --help") } ?: c.err("help: nothing about '$q'"))
                }
                0
            },
            Simple("man", "manual page for any command", "man <command>", comp = { r.names().toList() }) { a, c ->
                val n = a.firstOrNull() ?: return@Simple 1.also { c.out("What manual page do you want?") }
                val cmd = r.find(n)
                if (cmd != null) { val page = Man.page(cmd); return@Simple if (page.size > 20 && !c.piped) Pager.show(c, page) else { page.forEach { c.out(it) }; 0 } }
                c.exec("command man $n")   // Debian's own man pages
            },
            Simple("apropos", "find commands and apps by word", "apropos <word>", aliases = listOf("whatis")) { a, c ->
                val q = a.joinToString(" ").lowercase(); var n = 0
                r.all().filter { q in (it.name + " " + it.summary).lowercase() }.forEach { c.out("${it.name.padEnd(14)} (1) - ${it.summary}"); n++ }
                dev.cliui.apps.AppsRepo.all(app).filter { q in it.label.lowercase() }.forEach { c.out("${it.id.padEnd(14)} (app) - ${it.label}"); n++ }
                if (n == 0) { c.out("$q: nothing appropriate."); 1 } else 0
            },
            Simple("less", "pager: Space next · b back · /word · n · g G · q quit", "less [file]", aliases = listOf("more")) { a, c ->
                val text = a.firstOrNull()?.let { app.fs.read(it) ?: return@Simple 1.also { c.err("less: $it: No such file or directory") } }?.lines() ?: c.stdin
                if (c.piped || text.size <= 20) { text.forEach { c.out(it) }; 0 } else Pager.show(c, text)
            },
            Simple("nano", "text editor (CTRL+O save · CTRL+X exit · CTRL+W search)", "nano <file>", aliases = listOf("editor", "edit", "pico")) { a, c ->
                val f = a.firstOrNull { !it.startsWith("-") } ?: return@Simple 1.also { c.err("give a file name") }
                if (Editor.open(app, app.fs.real(f), modal = false)) 0 else 1
            },
            Simple("setup", "turn on everything cli-ui needs (asked automatically the first time)", "setup · setup -l (only list what is on/off)") { a, c -> Setup.run(c, app, a) },
        )
        // vim gets its own entry so `vim file` opens the modal editor
        r.add(Simple("vim", "modal editor: i a o insert · ESC normal · :w :q :wq :q! · dd yy p u · /search", "vim <file>", aliases = listOf("vi", "nvim")) { a, c ->
            val f = a.firstOrNull { !it.startsWith("-") } ?: return@Simple 1.also { c.err("give a file name") }
            if (Editor.open(app, app.fs.real(f), modal = true)) 0 else 1
        })
    }
}

/** less(1) in the line terminal: pages of 16 lines, asks for the next key. */
object Pager {
    suspend fun show(c: dev.cliui.core.Ctx, l: List<String>): Int {
        val h = 16; var top = 0; var pat = ""
        fun page() = l.drop(top).take(h).forEach { c.out(it) }
        page()
        while (true) {
            val end = top + h >= l.size
            val k = c.ask(if (end) "(END) " else ": ${(minOf(top + h, l.size) * 100 / l.size)}% ", listOf("q", "b", "/", "G")).trim()
            when {
                k == "q" -> return 0
                k.isEmpty() || k == "f" || k == " " -> { if (end) return 0; top += h; page() }
                k == "b" -> { top = maxOf(0, top - h); page() }
                k == "g" -> { top = 0; page() }
                k == "G" -> { top = maxOf(0, l.size - h); page() }
                k.startsWith("/") || k == "n" -> { if (k.startsWith("/")) pat = k.drop(1); val i = l.withIndex().firstOrNull { it.index > top && pat.isNotEmpty() && it.value.contains(pat, true) }?.index; if (i == null) c.err("Pattern not found") else { top = i; page() } }
            }
        }
    }
}
