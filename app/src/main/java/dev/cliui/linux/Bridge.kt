package dev.cliui.linux

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import dev.cliui.App
import dev.cliui.core.Ctx
import dev.cliui.core.Tone
import dev.cliui.term.Hub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * The Debian side (`/usr/lib/cliui/bin/sms`, `call`, `pkg`, `nmcli` …, from the cliui-tools package) talks to the launcher
 * over an abstract Unix socket. Protocol, one request per connection:
 *   client → "CLIUI1\t<cwd>\t<arg0>\u001f<arg1>…\n" then stdin lines, then a line "\u0004"
 *   server → output lines (stderr lines prefixed "\u0002"), then "\u0004<exit code>\n"
 * Only processes with our own uid (i.e. our proot) are accepted.
 */
object Bridge {
    const val NAME = "dev.cliui.bridge"

    fun start(app: App) = app.shell.scope.launch(Dispatchers.IO) {
        val server = runCatching { LocalServerSocket(NAME) }.getOrNull() ?: return@launch
        while (true) { val s = server.accept(); launch { handle(app, s) } }
    }

    private suspend fun handle(app: App, s: LocalSocket) = s.use {
        if (s.peerCredentials.uid != Process.myUid()) return@use
        val r = BufferedReader(InputStreamReader(s.inputStream)); val w = s.outputStream.bufferedWriter()
        val head = r.readLine()?.split('\t') ?: return@use
        if (head.firstOrNull() != "CLIUI1") return@use
        val argv = head.getOrElse(2) { "" }.split('\u001f').filter { it.isNotEmpty() }
        val input = generateSequence { r.readLine() }.takeWhile { it != "\u0004" }.toList()
        val lock = Any()
        val ctx = object : Ctx {
            override val stdin = input; override val piped = true; override val env = app.shell.env; override val job: dev.cliui.core.Job? = null
            override fun out(text: String, tone: Tone) = synchronized(lock) { text.lines().forEach { w.write(if (tone == Tone.ERROR) "\u0002$it" else it); w.newLine() }; w.flush() }
            override suspend fun ask(question: String, choices: List<String>, secret: Boolean) = Hub.ask(question, choices, secret)
            override suspend fun authenticate(scope: String, reason: String) = Hub.authenticate(scope, reason)
            override suspend fun exec(line: String) = app.shell.run(line, 1, null) { t, tone -> out(t, tone) }
            override suspend fun window(name: String) = true
        }
        val code = app.shell.dispatch(argv, ctx, 1)
        w.write("\u0004$code"); w.newLine(); w.flush()
    }
}
