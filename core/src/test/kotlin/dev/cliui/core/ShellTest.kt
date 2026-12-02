package dev.cliui.core

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import java.time.LocalDateTime

class MemFs : Fs {
    val files = mutableMapOf<String, String>()
    override val home = "/home/user"
    override var cwd = "/home/user"
    private fun abs(p: String) = if (p.startsWith("/")) p else "$cwd/$p"
    override fun read(path: String) = files[abs(path)]
    override fun write(path: String, text: String, append: Boolean): Boolean { files[abs(path)] = (if (append) files[abs(path)].orEmpty() else "") + text; return true }
    override fun list(dir: String) = files.keys.filter { it.startsWith("$dir/") }.map { it.removePrefix("$dir/").substringBefore('/') }.distinct()
    override fun isDir(path: String) = files.keys.any { it.startsWith("$path/") }
}

class FakeTerm : Terminal {
    val lines = mutableListOf<Pair<String, Tone>>()
    var answers = ArrayDeque<String>()
    override fun print(text: String, tone: Tone) { lines += text to tone }
    override suspend fun ask(question: String, choices: List<String>, secret: Boolean) = answers.removeFirstOrNull() ?: ""
    override suspend fun authenticate(scope: String, reason: String) = true
    override suspend fun window(name: String) = true
    fun text() = lines.joinToString("\n") { it.first }
}

class NoWindows : Windows {
    override fun list() = listOf(Windows.Info(0, "home", false, true, false))
    override fun focus(index: Int) = true
    override fun close(index: Int): String? = null
    override fun suspendCurrent(): Windows.Info? = null
    override fun background(): Windows.Info? = null
    override fun find(nameOrNumber: String): Int? = null
}

class ShellTest {
    private fun shell(): Triple<Shell, FakeTerm, MemFs> {
        val t = FakeTerm(); val fs = MemFs(); val r = Registry()
        val sh = Shell(r, t, fs)
        Builtins.register(r, sh, NoWindows(), { emptyList() }, "/var/spool/cron/crontabs/user")
        r.add(Simple("grep", "match lines") { a, c -> val hit = c.stdin.filter { a[0] in it }; hit.forEach { c.out(it) }; if (hit.isEmpty()) 1 else 0 })
        r.add(Simple("fail", "always fails") { _, c -> c.err("nope"); 1 })
        return Triple(sh, t, fs)
    }

    @Test fun pipesAndRedirects() = runBlocking {
        val (sh, t, fs) = shell()
        sh.run("echo hello world | grep world > out.txt")
        assertEquals("hello world\n", fs.files["/home/user/out.txt"])
        sh.run("echo second >> out.txt")
        assertEquals("hello world\nsecond\n", fs.files["/home/user/out.txt"])
        assertTrue(t.lines.isEmpty())
    }

    @Test fun andOrAndExitStatus() = runBlocking {
        val (sh, t, _) = shell()
        sh.run("fail && echo no || echo fallback")
        assertTrue("fallback" in t.text()); assertTrue("no" !in t.text().lines())
        sh.run("fail; echo \$?")
        assertEquals("1", t.lines.last().first)
    }

    @Test fun variablesQuotesAliases() = runBlocking {
        val (sh, t, _) = shell()
        sh.run("X=5; echo \$X '\$X' \"\$X\" ~")
        assertEquals("5 \$X 5 /home/user", t.lines.last().first)
        sh.run("alias hi='echo hello'; hi there")
        assertEquals("hello there", t.lines.last().first)
    }

    @Test fun backgroundJobs() = runBlocking {
        val (sh, t, _) = shell()
        sh.run("sleep 0.2 && echo later &")
        assertEquals(1, sh.jobs.size)
        kotlinx.coroutines.delay(800)
        assertTrue(t.text().contains("later")); assertTrue(t.text().contains("Done"))
    }

    @Test fun bashrcSource() = runBlocking {
        val (sh, _, fs) = shell()
        fs.files["/home/user/.bashrc"] = "# comment\nalias ll='ls -l'\nexport EDITOR=vim\n"
        sh.source("/home/user/.bashrc")
        assertEquals("ls -l", sh.aliases["ll"]); assertEquals("vim", sh.env["EDITOR"])
    }
}

class CronTest {
    @Test fun fields() {
        val t = LocalDateTime.of(2026, 12, 2, 7, 30) // Wednesday
        assertTrue(Cron.due(Cron.parse("30 7 * * 1-5 x")!!, t))
        assertTrue(!Cron.due(Cron.parse("30 7 * * 0,6 x")!!, t))
        assertTrue(Cron.due(Cron.parse("*/15 * * * * x")!!, t))
        assertTrue(Cron.due(Cron.parse("@daily x")!!, t.withHour(0).withMinute(0)))
        assertEquals(listOf("notify-send hi"), Cron.rebootCommands("@reboot notify-send hi\n* * * * * other"))
    }

    @Test fun atTimes() {
        val now = LocalDateTime.of(2026, 12, 2, 10, 0)
        assertEquals(now.plusMinutes(10) to 4, AtTime.parse(listOf("now", "+", "10", "min", "cmd"), now))
        assertEquals(LocalDateTime.of(2026, 12, 3, 7, 30) to 1, AtTime.parse(listOf("07:30", "cmd"), now))
    }
}

class PreferTest {
    private val all = listOf(
        Pkg("spotify", "Spotify", Source.PLAY, false, "music streaming", tags = "music"),
        Pkg("cmus", "cmus", Source.DEBIAN, true, "console music player", tags = "music"),
        Pkg("vlc", "VLC", Source.FDROID, false, "video & music player", tags = "music"),
        Pkg("ncspot", "ncspot", Source.DEBIAN, true, "Spotify client for the terminal", tags = "spotify music"),
    )

    @Test fun cliFirst() {
        assertEquals("cmus", Prefer.choose(all, "music")!!.pick.id)
        val c = Prefer.choose(all, "spotify")!!
        assertEquals("spotify", c.pick.id); assertEquals("ncspot", c.offerInstead!!.id)
        assertEquals("vlc", Prefer.choose(all, "music", allowed = setOf(Source.FDROID, Source.PLAY))!!.pick.id)
    }
}
