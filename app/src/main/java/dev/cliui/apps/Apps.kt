package dev.cliui.apps

import android.app.usage.UsageStatsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import androidx.core.content.FileProvider
import dev.cliui.App
import dev.cliui.core.Args
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.Tone
import dev.cliui.term.Hub
import java.io.File

/** Launchable apps. `id` is a short typed name: whatsapp, hdfc, youtube … */
object AppsRepo {
    /** system = came with the phone (Camera, Clock, Chrome…), even if updated since. */
    data class A(val id: String, val label: String, val pkg: String, val system: Boolean = false)
    fun all(c: Context): List<A> = c.getSystemService(LauncherApps::class.java).getActivityList(null, Process.myUserHandle())
        .map { A(it.label.toString().lowercase().replace(Regex("[^a-z0-9]+"), ""), it.label.toString(), it.applicationInfo.packageName,
            it.applicationInfo.flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) }
        .distinctBy { it.pkg }.sortedBy { it.id }
    fun find(c: Context, q: String) = all(c).let { l -> val k = q.lowercase().replace(Regex("[^a-z0-9]+"), ""); l.firstOrNull { it.id == k || it.pkg == q } ?: l.firstOrNull { it.id.startsWith(k) } }
}

object AppCommands {
    /** Apps the launcher drives in CLI mode: typing their name opens our window instead of their screen. */
    val CLI_MODE = mapOf("com.whatsapp" to "wa", "com.google.android.gm" to "mail", "com.google.android.apps.messaging" to "sms", "com.google.android.dialer" to "call list", "com.google.android.contacts" to "contacts", "com.google.android.apps.maps" to "route --help")

    /** notFound hook: an app name opens the app (or its CLI mode) as a window. */
    suspend fun launchByName(app: App, argv: List<String>, c: Ctx): Int? {
        if (argv.size > 1 && argv[1] != "--gui") return null
        val a = AppsRepo.find(app, argv[0]) ?: return null
        CLI_MODE[a.pkg]?.takeIf { "--gui" !in argv }?.let { return c.exec(it) }
        return open(app, a, c)
    }
    fun open(app: App, a: AppsRepo.A, c: Ctx): Int {
        val i = app.packageManager.getLaunchIntentForPackage(a.pkg) ?: return 1.also { c.err("${a.label} has no screen to open") }
        Hub.openGui(a.id, a.pkg); app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return 0
    }

    fun register(r: Registry, app: App) {
        r.add(
            Simple("open", "open an app, file or link with the right app", "open <app|file|url> [--gui]", aliases = listOf("xdg-open")) { a, c ->
                val t = a.firstOrNull { !it.startsWith("-") } ?: return@Simple 2.also { c.err("open what?") }
                if (Regex("^[a-z]+:").containsMatchIn(t)) return@Simple runCatching { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(t)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); 0 }.getOrElse { c.err("no app opens $t"); 1 }
                val f = app.fs.real(t)
                if (f.exists()) { val u = FileProvider.getUriForFile(app, "${app.packageName}.files", f); app.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, app.contentResolver.getType(u) ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)); return@Simple 0 }
                AppsRepo.find(app, t)?.let { open(app, it, c) } ?: 1.also { c.err("open: no app or file '$t'") }
            },
            Simple("which", "where a command or app comes from", "which <name>") { a, c ->
                a.forEach { n -> when { r.find(n) != null -> c.out("/usr/bin/$n  (cli-ui)"); AppsRepo.find(app, n) != null -> c.out("/apps/$n  (${AppsRepo.find(app, n)!!.pkg})"); else -> return@Simple c.exec("command -v $n") } }; 0
            },
            Simple("apps", "apps you installed (-a: also the phone's own, -s: only the phone's own)", "apps [-a|-s] [-l] [filter]\n  -a  all apps, including those that came with the phone\n  -s  only apps that came with the phone (Camera, Clock, Chrome…)\n  -l  long: also the Android package name", comp = { listOf("-a", "-s", "-l") }) { a, c ->
                val o = Args(a); val q = o.positional.firstOrNull()?.lowercase()
                val l = AppsRepo.all(app).filter { (o.has("a") || it.system == o.has("s")) && (q == null || q in it.id) && it.pkg != app.packageName }
                l.forEach { c.out(if (o.has("l")) "${it.id.padEnd(16)} ${it.label.padEnd(20)} ${it.pkg}" else "${it.id.padEnd(16)} ${it.label}") }
                if (l.isEmpty()) 1 else 0
            },
            Simple("ps", "running apps (usage access) — Debian processes: ps aux in linux") { a, c ->
                val um = app.getSystemService(UsageStatsManager::class.java); val now = System.currentTimeMillis()
                val l = um.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 3_600_000, now).filter { it.lastTimeUsed > now - 3_600_000 }.sortedByDescending { it.lastTimeUsed }
                if (l.isEmpty()) return@Simple 1.also { c.err("ps: needs Usage access — setup") }
                c.out("  LAST  APP"); l.forEach { c.out("${((now - it.lastTimeUsed) / 60000).toString().padStart(4)}m  ${it.packageName}") }; 0
            },
            Simple("top", "what uses the CPU and memory (helper gives per-app CPU)") { _, c -> c.exec("dumpsys cpuinfo | head -15") },
            Simple("copy", "copy to the clipboard (text, loc, number name, otp, file, or a pipe)", "copy <text> · copy number <name> · copy otp · cmd | copy", aliases = listOf("xclip", "wl-copy", "pbcopy")) { a, c ->
                val t = when (a.firstOrNull()) {
                    "number" -> dev.cliui.phone.Contacts.find(a.drop(1).joinToString(" ")).firstOrNull()?.let { "${it.name}: ${it.phones.firstOrNull()}" }
                    "otp" -> dev.cliui.phone.Sms.all(50).firstOrNull { Regex("""\b\d{4,8}\b""").containsMatchIn(it.body) && Regex("(?i)otp|code").containsMatchIn(it.body) }?.let { Regex("""\b\d{4,8}\b""").find(it.body)!!.value }
                    "loc" -> dev.cliui.nav.Navigator.here()?.let { "https://www.openstreetmap.org/?mlat=${it.first}&mlon=${it.second}" }
                    null -> c.stdin.joinToString("\n").ifEmpty { null }
                    else -> a.joinToString(" ")
                } ?: return@Simple 1.also { c.err("nothing to copy") }
                app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("cliui", t)); c.ok("📋 copied (${t.length} chars) · paste · long-press Paste in any app"); 0
            },
            Simple("paste", "print the clipboard (CTRL+V while typing)", aliases = listOf("wl-paste", "pbpaste")) { _, c -> val t = app.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(app)?.toString() ?: return@Simple 1; t.lines().forEach { c.out(it) }; 0 },
            Simple("share", "share text, a file, a contact or your location with any app", "share <text|file|loc|contact name> [to <app>]") { a, c -> Share.out(app, a, c) },
        )
    }
}

object Share {
    suspend fun out(app: App, a: List<String>, c: Ctx): Int {
        val ti = a.indexOf("to"); val what = if (ti >= 0) a.take(ti) else a; val to = if (ti >= 0) a.drop(ti + 1).joinToString(" ") else null
        val i = Intent(Intent.ACTION_SEND)
        val f = what.firstOrNull()?.let { app.fs.real(it) }?.takeIf { it.isFile }
        when {
            f != null -> { val u = FileProvider.getUriForFile(app, "${app.packageName}.files", f); i.type = app.contentResolver.getType(u) ?: "*/*"; i.putExtra(Intent.EXTRA_STREAM, u); i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            what.firstOrNull() == "loc" -> { val h = dev.cliui.nav.Navigator.here() ?: return 1.also { c.err("no location fix yet") }; i.type = "text/plain"; i.putExtra(Intent.EXTRA_TEXT, "I'm here: https://www.openstreetmap.org/?mlat=${h.first}&mlon=${h.second}#map=17/${h.first}/${h.second}") }
            what.firstOrNull() == "contact" -> { val x = dev.cliui.phone.Contacts.find(what.drop(1).joinToString(" ")).firstOrNull() ?: return 1; i.type = "text/plain"; i.putExtra(Intent.EXTRA_TEXT, "${x.name}: ${x.phones.joinToString()}") }
            else -> { i.type = "text/plain"; i.putExtra(Intent.EXTRA_TEXT, what.joinToString(" ").ifBlank { c.stdin.joinToString("\n") }) }
        }
        to?.let { AppsRepo.find(app, it)?.pkg }?.let { i.setPackage(it) }
        app.startActivity((if (i.`package` != null) i else Intent.createChooser(i, "share")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        c.dim("→ the app's own send screen opens; you press Send"); return 0
    }

    /** Something shared INTO the launcher: clipboard + ~/Inbox. */
    fun receive(app: App, i: Intent) {
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("shared", t)); Hub.feed("[sys] shared to you: ${t.take(60)} (on the clipboard)") }
        @Suppress("DEPRECATION") (i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { u ->
            val name = u.lastPathSegment?.substringAfterLast('/') ?: "shared-${System.currentTimeMillis()}"
            val dst = File(app.fs.homeDir, "Inbox/$name").apply { parentFile?.mkdirs() }
            app.contentResolver.openInputStream(u)?.use { inp -> dst.outputStream().use { inp.copyTo(it) } }
            Hub.feed("[sys] received file: ~/Inbox/$name")
        }
    }
}
