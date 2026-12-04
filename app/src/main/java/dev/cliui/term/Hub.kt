package dev.cliui.term

import dev.cliui.core.Terminal
import dev.cliui.core.Tone
import dev.cliui.core.Windows
import kotlinx.coroutines.CompletableDeferred
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** One line of scrollback. */
data class Line(val text: String, val tone: Tone)

/** One app window = one job. Its pending question survives CTRL+Z and comes back with fg. */
class Win(val name: String, val prompt: String) {
    val lines = ArrayList<Line>()
    var stopped = false
    var ask: Ask? = null
    var gui: String? = null           // package name when the window stands for a GUI app
    var running: kotlinx.coroutines.Job? = null   // the foreground command (CTRL+C cancels it)
}

class Ask(val question: String, val choices: List<String>, val secret: Boolean) { val answer = CompletableDeferred<String>() }

/** Which window a running command belongs to; follows it when the command opens another window. */
class WinCtx(@Volatile var win: Win) : kotlin.coroutines.AbstractCoroutineContextElement(Key) { companion object Key : kotlin.coroutines.CoroutineContext.Key<WinCtx> }

/**
 * The terminal, independent of the Activity so services (calls, SMS, notifications, cron) can print.
 * Window 0 is home: the shell and the live system/security feed. Every other app gets exactly one window.
 */
object Hub : Terminal, Windows {
    val wins = arrayListOf(Win("home", ""))
    var cur = 0; private set
    private var prev = 0
    /** The Activity redraws when this fires. */
    var onChange: (() -> Unit)? = null
    /** Biometric prompt provided by the Activity. */
    var biometric: (suspend (String) -> Boolean)? = null
    /** Scopes already unlocked in this session (sms, mail, contacts …). Cleared when the phone locks. */
    val unlocked = mutableSetOf<String>()
    /** Windows that need fingerprint / PIN once per session. */
    val locked = setOf("sms", "mail", "contacts", "call", "wa", "sec")
    val prompts = mapOf("sms" to "[sms]> ", "mail" to "[mail]> ", "call" to "[call]> ", "contacts" to "[contacts]> ", "wa" to "[wa]> ",
        "settings" to "[settings]> ", "pkg" to "[pkg]> ", "map" to "[map]> ", "nav" to "[nav]> ", "bluetoothctl" to "[bluetooth]# ", "w3m" to "[w3m]> ", "help" to "[help]> ")

    fun w(): Win = wins[cur]
    private fun changed() { onChange?.invoke() }

    // ---------- printing ----------
    override fun print(text: String, tone: Tone) { synchronized(this) { text.lines().forEach { w().lines += Line(it, tone) }; trim(w()) }; changed() }
    fun printTo(win: String, text: String, tone: Tone) { val x = wins.firstOrNull { it.name == win } ?: return; printWin(x, text, tone) }
    fun printWin(x: Win, text: String, tone: Tone) { synchronized(this) { (if (x in wins) x else w()).let { t -> text.lines().forEach { t.lines += Line(it, tone) }; trim(t) } }; changed() }
    /** Home feed line with a mandatory left timestamp (system + security only). */
    fun feed(text: String, tone: Tone = Tone.DIM) = printTo("home", "${LocalTime.now().format(HM)} $text", tone)
    private fun trim(x: Win) { while (x.lines.size > 2000) x.lines.removeAt(0) }
    fun clear(all: Boolean) { synchronized(this) { w().lines.clear(); if (all) wins[0].lines.clear() }; changed() }

    // ---------- questions on the prompt line ----------
    override suspend fun ask(question: String, choices: List<String>, secret: Boolean): String {
        val a = Ask(question, choices, secret); val win = kotlin.coroutines.coroutineContext[WinCtx]?.win ?: w(); win.ask = a; changed()
        return try { a.answer.await() } finally { if (win.ask === a) win.ask = null; changed() }
    }
    /** The Activity calls this on Enter when the current window has a pending question. */
    fun answer(text: String): Boolean { val a = w().ask ?: return false; print(a.question + if (a.secret) "•".repeat(text.length) else text, Tone.INPUT); a.answer.complete(text); return true }
    fun cancelAsk() { w().ask?.answer?.completeExceptionally(java.util.concurrent.CancellationException("^C")) }

    override suspend fun authenticate(scope: String, reason: String): Boolean {
        if (scope in unlocked) return true
        val ok = biometric?.invoke(reason) ?: false
        if (ok) { unlocked += scope; print("🔓 verified", Tone.DIM) }
        return ok
    }

    // ---------- windows ----------
    override suspend fun window(name: String): Boolean {
        val i = wins.indexOfFirst { it.name == name }
        if (name in locked && !authenticate(name, "Open $name")) return false
        if (i < 0) wins += Win(name, prompts[name] ?: "[$name]> ")
        focus(wins.indexOfFirst { it.name == name })
        kotlin.coroutines.coroutineContext[WinCtx]?.win = w()
        return true
    }
    fun openGui(label: String, pkg: String) { val i = wins.indexOfFirst { it.gui == pkg }; if (i >= 0) { focus(i); return }; wins += Win(label, "[$label]> ").also { it.gui = pkg }; focus(wins.lastIndex) }
    fun prompt(user: String, host: String, cwd: String): String = w().ask?.let { shortAsk(it.question) } ?: if (cur == 0) (dev.cliui.App.instance.shell.env["PS1"]?.let { ps1 -> dev.cliui.ui.Look.prompt(user, host, cwd, ps1) } ?: dev.cliui.ui.Look.prompt(user, host, cwd)) else w().prompt
    /** A long question is shown as the last output line; next to the cursor only its tail ("[y/N] ", "> "), so what you type stays visible. */
    fun shortAsk(q: String): String = if (q.length <= 24) q else Regex("""(\[[^\]]*\]:?\s*)$""").find(q.trimEnd())?.value?.let { it.trimEnd() + " " }
        ?: q.trimEnd().substringAfterLast(' ').takeIf { it.length <= 12 && (it.endsWith(":") || it.endsWith("?")) }?.let { "$it " } ?: "> "
    /** The question line drawn under the output while it waits for an answer. */
    fun pendingLine(): Line? = w().ask?.question?.takeIf { it.length > 24 }?.let { Line(it.trimEnd(), Tone.ACCENT) }

    override fun list() = wins.mapIndexed { i, x -> Windows.Info(i, x.name, x.stopped, i == cur, i == prev, if (x.ask != null) "(paused: ${x.ask!!.question.trim().take(28)})" else "") }
    override fun focus(index: Int): Boolean { if (index !in wins.indices) return false; if (index != cur) prev = cur; cur = index; w().stopped = false; changed(); return true }
    override fun close(index: Int): String? {
        if (index == 0) return "home can't be closed"
        val x = wins.getOrNull(index) ?: return "no such job"
        if (x.name == "call" && dev.cliui.phone.Calls.active().isNotEmpty()) return "a call is running — end it first"
        if (x.name == "nav") dev.cliui.nav.Navigator.stop()
        x.running?.cancel(); x.ask?.answer?.completeExceptionally(java.util.concurrent.CancellationException("closed"))
        wins.removeAt(index); if (cur >= index) cur = (if (prev < wins.size && prev != index) prev else 0).coerceAtMost(wins.lastIndex); prev = 0; changed(); return null
    }
    override fun suspendCurrent(): Windows.Info? { if (cur == 0) return null; val n = cur; w().stopped = true; focus(if (prev != n && prev < wins.size) prev else 0); print("[${n + 1}]+  Stopped                 ${wins[n].name}", Tone.OK); return list()[n] }
    override fun background(): Windows.Info? { if (cur == 0) return null; val n = cur; focus(if (prev != n && prev < wins.size) prev else 0); return list()[n] }
    override fun find(nameOrNumber: String): Int? {
        val s = nameOrNumber.removePrefix("%")
        if (s.isEmpty()) return wins.indexOfFirst { it.stopped }.takeIf { it > 0 } ?: prev
        s.toIntOrNull()?.let { return (it - 1).takeIf { i -> i in wins.indices } }
        return wins.indexOfFirst { it.name == s || it.gui == s }.takeIf { it >= 0 }
    }
    fun next(d: Int) = focus(((cur + d) % wins.size + wins.size) % wins.size)

    private val HM = DateTimeFormatter.ofPattern("HH:mm")
}
