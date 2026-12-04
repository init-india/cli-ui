package dev.cliui.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** App windows as jobs. Implemented by the terminal UI. */
interface Windows {
    data class Info(val index: Int, val name: String, val stopped: Boolean, val current: Boolean, val previous: Boolean, val note: String = "")
    fun list(): List<Info>
    fun focus(index: Int): Boolean
    fun close(index: Int): String?          // null = closed, else the reason it can't
    fun suspendCurrent(): Info?
    fun background(): Info?
    fun find(nameOrNumber: String): Int?
}

/** Shell builtins and job control. Everything here is pure Kotlin so it runs in unit tests too. */
object Builtins {
    fun register(r: Registry, sh: Shell, win: Windows, history: () -> List<String>, crontabPath: String) {
        r.add(
            Simple("echo", "print arguments", "echo [-n] [text…]") { a, c -> c.out(a.filterNot { it == "-n" || it == "-e" }.joinToString(" ")); 0 },
            Simple("true", "do nothing, successfully") { _, _ -> 0 },
            Simple("false", "do nothing, unsuccessfully") { _, _ -> 1 },
            Simple("alias", "define or list aliases (add them to ~/.bashrc to keep them)", "alias [name='command']…") { a, c ->
                if (a.isEmpty()) sh.aliases.forEach { (k, v) -> c.out("alias $k='$v'") }
                a.forEach { x -> if ('=' in x) sh.aliases[x.substringBefore('=')] = x.substringAfter('=').trim('\'', '"') else sh.aliases[x]?.let { c.out("alias $x='$it'") } ?: return@Simple 1 }
                0
            },
            Simple("unalias", "remove aliases", "unalias name…") { a, _ -> a.forEach { sh.aliases.remove(it) }; 0 },
            Simple("export", "set environment variables", "export NAME=value…") { a, c ->
                if (a.isEmpty()) sh.env.forEach { (k, v) -> c.out("declare -x $k=\"$v\"") }
                a.filter { '=' in it }.forEach { sh.env[it.substringBefore('=')] = it.substringAfter('=') }; 0
            },
            Simple("env", "print the environment") { _, c -> sh.env.forEach { (k, v) -> c.out("$k=$v") }; 0 },
            Simple("source", "run commands from a file in this shell", "source <file> · . <file>", listOf(".")) { a, c ->
                val p = a.firstOrNull() ?: return@Simple 2.also { c.err("source: filename argument required") }
                sh.source(if (p.startsWith("~")) sh.fs.home + p.drop(1) else p, quiet = false)
            },
            Simple("sleep", "wait", "sleep N[s|m|h|d]") { a, c ->
                val m = Regex("""^(\d+(?:\.\d+)?)([smhd]?)$""").find(a.firstOrNull() ?: "1") ?: return@Simple 1.also { c.err("sleep: invalid time interval '${a.firstOrNull()}'") }
                val ms = (m.groupValues[1].toDouble() * mapOf("" to 1, "s" to 1, "m" to 60, "h" to 3600, "d" to 86400)[m.groupValues[2]]!! * 1000).toLong()
                val end = System.currentTimeMillis() + ms
                while (System.currentTimeMillis() < end) { if (c.job?.cancelled == true) return@Simple 143; delay(minOf(250, end - System.currentTimeMillis())) }
                0
            },
            Simple("history", "previous commands (↑ ↓, !!, CTRL+R)", "history [N]") { a, c ->
                val h = history(); val n = a.firstOrNull()?.toIntOrNull() ?: h.size
                h.withIndex().toList().takeLast(n).forEach { (i, l) -> c.out("${(i + 1).toString().padStart(5)}  $l") }; 0
            },
            Simple("type", "how a name would run", "type name") { a, c ->
                a.forEach { n -> c.out(when { sh.aliases[n] != null -> "$n is aliased to '${sh.aliases[n]}'"; r.find(n) != null -> "$n is a cli-ui command"; else -> "$n is /usr/bin/$n (Debian)" }) }; 0
            },
            // ---- job control: app windows are jobs; `cmd &` adds background shell jobs ----
            Simple("jobs", "list jobs: open app windows, background commands, navigation",
                "jobs\n  [n]+ current  [n]- previous   Running / Stopped (paused with CTRL+Z)\n  fg %n | fg name · bg · kill %n · kill %b1 (background command)") { _, c ->
                win.list().filter { it.index > 0 }.forEach { w -> c.out("[${w.index + 1}]${if (w.current) "+" else if (w.previous) "-" else " "}  ${(if (w.stopped) "Stopped" else "Running").padEnd(22)} ${w.name}${if (w.note.isNotEmpty()) "   " + w.note else ""}") }
                sh.jobs.forEach { j -> c.out("[b${j.id}]   ${"Running".padEnd(22)} ${j.cmd} &") }
                0
            },
            Simple("fg", "bring a job to the front", "fg [%n | name]", comp = { win.list().drop(1).map { it.name } }) { a, c ->
                val i = win.find(a.firstOrNull() ?: "") ?: return@Simple 1.also { c.err("fg: ${a.firstOrNull() ?: "current"}: no such job") }
                if (win.focus(i)) 0 else 1
            },
            Simple("bg", "leave the current job running and go back") { _, c -> win.background()?.let { c.out("[${it.index + 1}]+ ${it.name} &"); 0 } ?: 1.also { c.err("bg: no current job") } },
            Simple("killall", "close every window except home (and stop the apps in them); killall <app> stops one app", "killall · killall <app>") { a, c ->
                if (a.isNotEmpty()) return@Simple c.exec("am force-stop " + a.joinToString(" ") { Lexer.quote(it) })
                var n = 0
                sh.jobs.toList().forEach { j -> j.cancel(); sh.jobs.remove(j); n++ }
                while (true) { val l = win.list(); val i = l.lastOrNull { it.index > 0 }?.index ?: break; val r = win.close(i); if (r != null) { c.err("killall: ${l[i].name}: $r"); break }; n++ }
                c.out(if (n == 0) "nothing to close" else "$n closed"); 0
            },
            Simple("kill", "end a job (%n, %b1) or stop an app", "kill %n · kill %b1 · kill <app> · kill all (= killall) · kill -9 <pid>") { a, c ->
                if (a.firstOrNull() in setOf("all", "-a", "%all")) return@Simple c.exec("killall")
                val t = a.firstOrNull { !it.startsWith("-") } ?: return@Simple 2.also { c.err("kill: usage: kill %job | app") }
                if (t.startsWith("%b")) { val j = sh.jobs.firstOrNull { it.id == t.drop(2).toIntOrNull() } ?: return@Simple 1.also { c.err("kill: $t: no such job") }; j.cancel(); sh.jobs.remove(j); c.out("[b${j.id}]+  Terminated              ${j.cmd}"); return@Simple 0 }
                if (t.startsWith("%")) { val i = win.find(t) ?: return@Simple 1.also { c.err("kill: $t: no such job") }; win.close(i)?.let { c.err("kill: $it"); return@Simple 1 }; c.out("[${i + 1}]   Terminated"); return@Simple 0 }
                c.exec("am force-stop $t")
            },
            // ---- at / cron ----
            At.command(sh), At.atq(), At.atrm(),
            Simple("crontab", "repeat commands on a schedule", "crontab -l | -e | -r | <file>\n  m h dom mon dow command   (* , - /  and @hourly @daily @weekly @monthly @reboot)\n  30 7 * * 1-5  sms send mom \"good morning\"") { a, c ->
                when (a.firstOrNull()) {
                    "-l" -> sh.fs.read(crontabPath)?.removeSuffix("\n")?.lines()?.forEach { c.out(it) } ?: return@Simple 1.also { c.err("no crontab for ${sh.env["USER"]}") }
                    "-r" -> sh.fs.write(crontabPath, "", false)
                    "-e" -> { if (sh.fs.read(crontabPath).isNullOrBlank()) sh.fs.write(crontabPath, CRON_TEMPLATE, false); val st = c.exec("${sh.env["EDITOR"] ?: "nano"} $crontabPath"); if (st == 0) c.out("crontab: installing new crontab") }
                    null -> return@Simple 1.also { c.err("usage: crontab [-l | -e | -r | file]") }
                    else -> { val t = sh.fs.read(a[0]) ?: return@Simple 1.also { c.err("crontab: ${a[0]}: No such file") }; sh.fs.write(crontabPath, t, false); c.out("crontab: installing new crontab") }
                }
                0
            },
        )
    }

    /** Run due crontab lines every minute, and @reboot lines once. */
    fun startCron(sh: Shell, crontabPath: String) {
        sh.fs.read(crontabPath)?.let { t -> Cron.rebootCommands(t).forEach { sh.scope.launch { sh.run(it) } } }
        sh.scope.launch {
            var lastMin = -1L
            while (isActive) {
                val now = LocalDateTime.now(); val k = now.withSecond(0).withNano(0).toString().hashCode().toLong()
                if (k != lastMin) { lastMin = k; sh.fs.read(crontabPath)?.let { t -> Cron.dueCommands(t, now).forEach { cmd -> sh.scope.launch { sh.run(cmd) } } } }
                delay(15_000)
            }
        }
    }

    const val CRON_TEMPLATE = "# m h  dom mon dow   command\n# 30 7 * * 1-5  sms send mom \"good morning\"\n# */30 * * * *  nmcli radio wifi on\n# @hourly        notify-send \"stretch\"\n"
}

/** at(1): run a command once at a time. */
object At {
    data class AtJob(val id: Int, val time: LocalDateTime, val cmd: String, val handle: kotlinx.coroutines.Job)
    private val q = mutableListOf<AtJob>(); private var n = 0
    private val fmt = DateTimeFormatter.ofPattern("EEE MMM d HH:mm yyyy")

    fun command(sh: Shell) = Simple("at", "run a command later", "at HH:MM <command…> · at now + 10 min <command…> · echo \"cmd\" | at 07:30\n  atq lists jobs · atrm n removes one") { a, c ->
        val (t, used) = AtTime.parse(a, LocalDateTime.now()) ?: return@Simple 1.also { c.err("at: garbled time") }
        val cmd = a.drop(used).joinToString(" ").ifBlank { c.stdin.joinToString("; ") }
        if (cmd.isBlank()) return@Simple 1.also { c.err("at: give a command") }
        val id = ++n
        val h = sh.scope.launch { delay(java.time.Duration.between(LocalDateTime.now(), t).toMillis().coerceAtLeast(0)); q.removeAll { it.id == id }; sh.run(cmd) }
        q += AtJob(id, t, cmd, h)
        c.ok("job $id at ${t.format(fmt)}"); 0
    }
    fun atq() = Simple("atq", "list pending at jobs") { _, c -> q.forEach { c.out("${it.id}\t${it.time.format(fmt)}\t${it.cmd}") }; 0 }
    fun atrm() = Simple("atrm", "remove an at job", "atrm n") { a, c -> val j = q.firstOrNull { it.id == a.firstOrNull()?.toIntOrNull() } ?: return@Simple 1.also { c.err("atrm: no such job") }; j.handle.cancel(); q.remove(j); 0 }
}
