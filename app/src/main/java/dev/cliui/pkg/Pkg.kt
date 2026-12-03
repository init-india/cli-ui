package dev.cliui.pkg

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import dev.cliui.App
import dev.cliui.Flavor
import dev.cliui.core.Args
import dev.cliui.core.Ctx
import dev.cliui.core.Pkg
import dev.cliui.core.Prefer
import dev.cliui.core.Registry
import dev.cliui.core.Source
import dev.cliui.core.SubCommand
import dev.cliui.core.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.jar.JarFile

/**
 * F-Droid repositories, index v2. entry.jar is signed by the repo key: we pin each repo's certificate fingerprint,
 * verify the jar, read entry.json → the SHA-256 of index-v2.json, download and check it, then cache it.
 */
object FDroid {
    /** repo → SHA-256 of the signing certificate (pinned). */
    val REPOS = mapOf(
        "https://f-droid.org/repo" to "43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab",
        "https://apt.izzysoft.de/fdroid/repo" to "3bf0d6abfeae2f401707b6d966be743bf0eee49c2561b9ba39073711f628937a",
    )
    data class App(val pkg: String, val name: String, val summary: String, val version: String, val code: Long, val apk: String, val sha256: String, val size: Long, val repo: String, val categories: String)

    private fun cacheFile(repo: String) = File(dev.cliui.App.instance.cacheDir, "fdroid-${repo.hashCode()}.json")

    suspend fun update(c: Ctx) = withContext(Dispatchers.IO) {
        REPOS.forEach { (repo, pin) -> runCatching {
            val jar = File(dev.cliui.App.instance.cacheDir, "entry.jar"); URL("$repo/entry.jar").openStream().use { i -> jar.outputStream().use { i.copyTo(it) } }
            val entry = JarFile(jar, true).use { jf -> val e = jf.getJarEntry("entry.json"); val text = jf.getInputStream(e).bufferedReader().readText()   // reading fully triggers signature checks
                val cert = e.codeSigners?.firstOrNull()?.signerCertPath?.certificates?.firstOrNull() ?: error("entry.jar is not signed")
                val fp = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
                if (fp != pin) error("repo key mismatch for $repo"); JSONObject(text) }
            val idx = entry.getJSONObject("index"); val want = idx.getString("sha256")
            val bytes = URL(repo + idx.getString("name")).readBytes()
            if (MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } != want) error("index checksum mismatch")
            cacheFile(repo).writeBytes(bytes); c.out("Get: $repo index-v2.json [${bytes.size / 1024} kB]")
        }.onFailure { c.err("E: $repo: ${it.message}") } }
    }

    fun apps(): List<App> = REPOS.keys.flatMap { repo ->
        val f = cacheFile(repo); if (!f.exists()) return@flatMap emptyList()
        val pk = JSONObject(f.readText()).getJSONObject("packages")
        pk.keys().asSequence().mapNotNull { id -> runCatching {
            val p = pk.getJSONObject(id); val meta = p.getJSONObject("metadata")
            val v = p.getJSONObject("versions").let { vs -> vs.getJSONObject(vs.keys().next()) }
            val man = v.getJSONObject("manifest"); val file = v.getJSONObject("file")
            fun loc(o: JSONObject?, k: String) = o?.optJSONObject(k)?.let { it.optString("en-US").ifEmpty { it.optString(it.keys().asSequence().firstOrNull() ?: "") } } ?: ""
            App(id, loc(meta, "name").ifEmpty { id }, loc(meta, "summary"), man.optString("versionName"), man.optLong("versionCode"), repo + file.getString("name"), file.getString("sha256"), file.optLong("size"), repo, meta.optJSONArray("categories")?.join(" ") ?: "")
        }.getOrNull() }.toList()
    }
}

/** PackageInstaller session. On Android 12+ apps we installed update without a prompt. */
object Installer {
    suspend fun install(c: Ctx, a: FDroid.App): Boolean = withContext(Dispatchers.IO) {
        val app = dev.cliui.App.instance
        val tmp = File(app.cacheDir, "${a.pkg}.apk"); val md = MessageDigest.getInstance("SHA-256")
        c.out("Get: ${a.apk} [${a.size / 1_000_000} MB]")
        URL(a.apk).openStream().use { i -> tmp.outputStream().use { o -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n); o.write(b, 0, n) } } }
        if (md.digest().joinToString("") { "%02x".format(it) } != a.sha256) { tmp.delete(); c.err("E: checksum mismatch — not installed"); return@withContext false }
        c.out("Verifying SHA-256 against the signed index... OK")
        val pi = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(a.pkg)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s -> s.openWrite("base.apk", 0, tmp.length()).use { o -> tmp.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val pIntent = PendingIntent.getBroadcast(app, id, Intent("dev.cliui.INSTALLED").setPackage(app.packageName), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            s.commit(pIntent.intentSender) }
        tmp.delete(); c.out("→ Android confirms the install the first time (one tap); updates later are silent", Tone.WARN); true
    }
}

object PkgCommand {
    private fun installed(pkg: String) = runCatching { dev.cliui.App.instance.packageManager.getPackageInfo(pkg, 0) }.getOrNull()

    /** Debian CLI tools that replace phone apps; used to prefer the command-line version. */
    private val DEB_ALTERNATIVES = listOf(
        Pkg("cmus", "cmus", Source.DEBIAN, true, "small, fast console music player", tags = "music player audio"),
        Pkg("mpv", "mpv", Source.DEBIAN, true, "media player for the terminal (audio + video, YouTube with yt-dlp)", tags = "video music player youtube"),
        Pkg("ncspot", "ncspot", Source.DEBIAN, true, "Spotify client for the terminal (Premium)", tags = "spotify music"),
        Pkg("yt-dlp", "yt-dlp", Source.DEBIAN, true, "download or stream YouTube and 1000+ sites", tags = "youtube video download"),
        Pkg("neomutt", "neomutt", Source.DEBIAN, true, "console mail client", tags = "email mail gmail"),
        Pkg("taskwarrior", "taskwarrior", Source.DEBIAN, true, "to-do lists from the command line", tags = "todo tasks"),
        Pkg("khal", "khal", Source.DEBIAN, true, "calendar in the terminal (CalDAV)", tags = "calendar"),
        Pkg("calcurse", "calcurse", Source.DEBIAN, true, "calendar and scheduling", tags = "calendar todo"),
        Pkg("abook", "abook", Source.DEBIAN, true, "address book", tags = "contacts"),
        Pkg("ddgr", "ddgr", Source.DEBIAN, true, "DuckDuckGo search from the terminal", tags = "search web"),
        Pkg("w3m", "w3m", Source.DEBIAN, true, "text web browser", tags = "browser web"),
        Pkg("translate-shell", "translate-shell", Source.DEBIAN, true, "translate from the command line (trans)", tags = "translate"),
        Pkg("qalc", "qalc", Source.DEBIAN, true, "powerful calculator", tags = "calculator"),
        Pkg("tesseract-ocr", "tesseract-ocr", Source.DEBIAN, true, "read text from photos (OCR)", tags = "scanner ocr"),
        Pkg("zbar-tools", "zbar-tools", Source.DEBIAN, true, "zbarimg: read QR and barcodes", tags = "qr barcode scanner"),
        Pkg("weechat", "weechat", Source.DEBIAN, true, "chat client (IRC, Matrix via plugin)", tags = "chat messenger"),
    )

    /** Well-known Play-only apps (Play has no search API for other apps; these open the Play page). */
    private val PLAY = listOf("com.whatsapp" to "WhatsApp messenger", "com.spotify.music" to "Spotify music", "com.google.android.youtube" to "YouTube video", "com.google.android.apps.maps" to "Google Maps map navigation", "com.phonepe.app" to "PhonePe UPI payments", "com.snapwork.hdfc" to "HDFC Bank", "com.ubercab" to "Uber cab ride", "com.application.zomato" to "Zomato food delivery", "net.one97.paytm" to "Paytm payments", "com.instagram.android" to "Instagram")

    private fun catalog(app: dev.cliui.App): List<Pkg> {
        val deb = if (Flavor.LINUX_DOWNLOADS) DEB_ALTERNATIVES.map { it.copy(installed = File(app.fs.rootfs, "usr/share/doc/${it.id}").exists()) } else emptyList()
        val fd = FDroid.apps().map { Pkg(it.pkg.substringAfterLast('.'), it.name, Source.FDROID, false, it.summary, it.version, (it.size / 1_000_000).toInt(), it.categories, cliMode = it.pkg in dev.cliui.apps.AppCommands.CLI_MODE, packageName = it.pkg, installed = installed(it.pkg) != null) }
        val play = PLAY.map { (p, t) -> Pkg(p.substringAfterLast('.'), t.substringBefore(' ').let { if (it.length < 3) t else it }, Source.PLAY, false, t, tags = t.lowercase(), cliMode = p in dev.cliui.apps.AppCommands.CLI_MODE, packageName = p, installed = installed(p) != null) }
        return deb + fd + play
    }

    private fun kind(p: Pkg) = if (p.cli) "[cli]" else if (p.cliMode) "[app · cli mode]" else "[app]"

    fun register(r: Registry, app: dev.cliui.App) {
        r.add(dev.cliui.core.Simple("install", "install an app or tool (same as pkg install)", "install <name|words> [--gui]") { a, c -> c.exec("pkg install " + a.joinToString(" ") { dev.cliui.core.Lexer.quote(it) }) },
            dev.cliui.core.Simple("uninstall", "remove apps (same as pkg remove)", "uninstall <app…>") { a, c -> c.exec("pkg remove " + a.joinToString(" ") { dev.cliui.core.Lexer.quote(it) }) })
        r.add(object : SubCommand() {
            override val name = "pkg"; override val window = "pkg"
            override val summary = "apps from Debian, F-Droid and Play — command-line versions first"
            override val help = """Usage: pkg <command> [args]
  search <words>        built-in · Debian · F-Droid · Play, CLI tools first (★ = what install picks)
  install <name|words>  installs the CLI version when there is one; --gui for the app; --source=debian|fdroid|play; -y
  remove <app…>         uninstall (y/N + fingerprint)
  update                refresh the signed F-Droid indexes (and apt)
  list --upgradable     what has updates · list --installed
  upgrade [-y] [app…]   F-Droid apps update silently; Play apps are updated by Play
  show <app>            details"""
            override val subs: Map<String, suspend (List<String>, Ctx) -> Int> = mapOf(
                "search" to { a, c -> val l = Prefer.search(catalog(app), a.joinToString(" ")); if (l.isEmpty()) 1.also { c.err("no package matches") } else { c.out("Sorting... Done\nFull Text Search... Done"); l.take(30).forEachIndexed { i, p -> c.out("${if (i == 0) "★" else " "} ${p.id}/${p.source.label} ${p.version} ${kind(p)}${if (p.installed) " [installed]" else ""}\n    ${p.summary}", if (p.cli) Tone.OK else Tone.NORMAL) }; 0 } },
                "install" to { a, c -> install(app, Args(a), c) },
                "remove" to { a, c -> remove(app, a, c) }, "rm" to { a, c -> remove(app, a, c) }, "uninstall" to { a, c -> remove(app, a, c) },
                "update" to { _, c -> FDroid.update(c); if (Flavor.LINUX_DOWNLOADS && app.linux.installed()) c.exec("apt-get update -q"); val n = upgradable(app).size; c.out(if (n > 0) "$n apps can be upgraded. Run 'pkg list --upgradable' to see them." else "All apps are up to date."); 0 },
                "list" to { a, c -> if ("--upgradable" in a) { c.out("Listing... Done"); upgradable(app).forEach { (f, cur) -> c.out("${f.pkg}/f-droid ${f.version} [upgradable from: $cur]") }; 0 } else c.exec("apps") },
                "upgrade" to { a, c -> val l = upgradable(app).filter { (f, _) -> a.none { !it.startsWith("-") } || f.pkg in a || f.name.lowercase() in a }; if (l.isEmpty()) 0.also { c.out("0 upgraded, 0 newly installed, 0 to remove.") } else if (!Flavor.APK_INSTALLS) { l.forEach { (f, _) -> openFdroid(app, f.pkg) }; 0 } else { if ("-y" !in a && !c.confirm("upgrade ${l.size} apps?")) 1 else { l.forEach { (f, _) -> Installer.install(c, f) }; c.out("${l.size} upgraded. Play apps are kept current by Play."); 0 } } },
                "show" to { a, c -> FDroid.apps().firstOrNull { it.pkg == a.firstOrNull() || it.name.equals(a.joinToString(" "), true) }?.let { c.out("Package: ${it.pkg}\nVersion: ${it.version}\nRepo: ${it.repo}\nDescription: ${it.summary}"); 0 } ?: 1 },
            )
            override fun complete(args: List<String>) = if (args.size <= 1) subs.keys.toList() + "--help" else emptyList()
        })
    }

    private fun upgradable(app: dev.cliui.App) = FDroid.apps().mapNotNull { f -> installed(f.pkg)?.let { pi -> if (pi.longVersionCode < f.code) f to (pi.versionName ?: "") else null } }

    private suspend fun install(app: dev.cliui.App, o: Args, c: Ctx): Int {
        val q = o.positional.joinToString(" ")
        val allowed = o.str("source")?.let { s -> Source.values().filter { it.label.startsWith(s) || it.name.lowercase() == s }.toSet() } ?: Source.values().toSet()
        val choice = Prefer.choose(catalog(app), q, o.has("gui"), allowed) ?: return 100.also { c.out("E: Unable to locate package $q"); c.dim("try: pkg update · pkg search ${q.split(' ').first()}") }
        var pick = choice.pick
        choice.offerInstead?.let { alt -> c.out("Note: a command-line version exists — ${alt.id} (${alt.summary}).", Tone.ACCENT); if (o.has("y") || c.ask("install ${alt.id} instead? [Y/n] ", listOf("y", "n")).trim().lowercase() != "n") pick = alt }
        if (pick.installed) return 0.also { c.out("${pick.id} is already the newest version.") }
        c.out("The following NEW package will be installed:\n  ${pick.id} ${kind(pick)} from ${pick.source.label}")
        if (!o.has("y") && c.ask("Do you want to continue? [Y/n] ", listOf("y", "n")).trim().lowercase() == "n") return 1.also { c.out("Abort.") }
        return when (pick.source) {
            Source.DEBIAN -> c.exec("apt-get install -y ${pick.id}")
            Source.BUILTIN -> 0
            Source.FDROID -> { val f = FDroid.apps().first { it.pkg == pick.packageName }; if (Flavor.APK_INSTALLS) (if (Installer.install(c, f)) 0 else 1) else { openFdroid(app, f.pkg); 0 } }
            Source.PLAY -> { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${pick.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); c.out("→ ${pick.name} is on Google Play: its page opened — tap Install, then come back. Play keeps it updated.", Tone.ACCENT); 0 }
        }
    }

    private fun openFdroid(app: dev.cliui.App, pkg: String) { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    private suspend fun remove(app: dev.cliui.App, a: List<String>, c: Ctx): Int {
        val apps = a.flatMap { it.split(',') }.filter { it.isNotBlank() }.mapNotNull { dev.cliui.apps.AppsRepo.find(app, it.trim()) }
        if (apps.isEmpty()) return 1.also { c.err("pkg remove <app…>") }
        apps.forEach { c.out("  ${it.label} (${it.pkg})") }
        if (!c.confirm("remove ${apps.size} app(s)?") || !c.authenticate("delete", "Uninstall ${apps.joinToString { it.label }}")) return 1
        apps.forEach { x ->
            val sys = (app.packageManager.getApplicationInfo(x.pkg, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            if (sys) c.out("${x.label} is part of the phone — it can only be disabled: pm disable-user ${x.pkg} (helper)", Tone.WARN)
            else dev.cliui.sys.Privileged.run("pm uninstall --user 0 ${x.pkg}")?.let { c.out(it.second.trim()) } ?: app.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${x.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return 0
    }
}
