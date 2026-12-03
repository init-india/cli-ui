package dev.cliui.linux

import android.system.Os
import dev.cliui.App
import dev.cliui.Flavor
import dev.cliui.core.Ctx
import dev.cliui.core.Lexer
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.Tone
import dev.cliui.term.AppFs
import dev.cliui.term.Hub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest

/**
 * Debian inside the app, no root.
 *   F-Droid build: official Debian rootfs (debuerreotype, the one Debian's container images use), checked with SHA-256,
 *                  run with proot (shipped as libproot.so in nativeLibraryDir so it may execute — W^X). apt works.
 *   Play build:    Google Play forbids downloading executable code, so only BusyBox and the tools packed in the APK run.
 * Linux commands typed in the terminal (ls, grep, awk …) run here; pipes mix freely with phone commands.
 */
class LinuxLayer(private val app: App, private val fs: AppFs) {
    private val lib = File(app.applicationInfo.nativeLibraryDir)
    private val proot = File(lib, "libproot.so")
    private val busybox = File(lib, "libbusybox.so")
    private val bbBin = File(app.filesDir, "linux/bb").apply { mkdirs() }

    fun installed() = if (Flavor.LINUX_DOWNLOADS) File(fs.rootfs, "bin/sh").exists() else busybox.exists()

    /** Run argv in Debian (or BusyBox). stdin = ctx.stdin, output streamed into ctx. */
    suspend fun exec(argv: List<String>, c: Ctx): Int {
        if (!installed()) { c.err("bash: ${argv[0]}: command not found"); c.dim(if (Flavor.LINUX_DOWNLOADS) "  Debian is not installed yet — linux-install (about 30 MB)" else "  this Google Play build has the BusyBox tools only"); return 127 }
        if (!PhoneFs.ensure(argv, c)) return 1
        val line = argv.joinToString(" ") { Lexer.quote(it) }
        val st = run(line, c)
        if (st == 127 && Flavor.LINUX_DOWNLOADS && !c.piped && c.job == null) {
            val pkg = withContext(Dispatchers.IO) { capture("command -v apt-file >/dev/null && apt-file -l search -x 'bin/${argv[0]}$' | head -1 || (apt-cache show ${Lexer.quote(argv[0])} >/dev/null 2>&1 && echo ${argv[0]})") }.trim()
            if (pkg.isNotEmpty() && c.ask("Command '${argv[0]}' not found, but it is in Debian: apt install $pkg\ninstall now? [Y/n] ", listOf("y", "n")).trim().lowercase() != "n") { if (run("apt-get install -y $pkg", c) == 0) return run(line, c) }
        }
        return st
    }

    private fun command(line: String): List<String> = if (Flavor.LINUX_DOWNLOADS) listOf(
        proot.path, "--kill-on-exit", "-0", "--link2symlink", "-r", fs.rootfs.path,
        "-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "${fs.homeDir.path}:/home/user", "-b", "/storage/emulated/0:/sdcard",
        "-w", fs.cwd, "/usr/bin/env", "-i", "HOME=/home/user", "USER=${app.store.cfg("user")}", "LANG=C.UTF-8", "TERM=dumb",
        "PATH=/usr/lib/cliui/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin", "/bin/bash", "-c", line,
    ) else listOf(busybox.path, "sh", "-c", line)

    private fun env(pb: ProcessBuilder) = pb.apply {
        environment()["PROOT_TMP_DIR"] = app.cacheDir.path
        environment()["PROOT_LOADER"] = File(lib, "libproot-loader.so").path
        if (!Flavor.LINUX_DOWNLOADS) { environment()["PATH"] = bbBin.path; environment()["HOME"] = fs.homeDir.path }
    }

    suspend fun run(line: String, c: Ctx): Int = withContext(Dispatchers.IO) {
        val coroutineContext = this.coroutineContext
        val p = env(ProcessBuilder(command(line))).directory(if (Flavor.LINUX_DOWNLOADS) app.filesDir else fs.real(fs.cwd).takeIf { it.isDirectory } ?: fs.homeDir).start()
        coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { if (it != null) p.destroyForcibly() }   // CTRL+C / kill %n
        coroutineScope {
            launch { p.outputStream.bufferedWriter().use { w -> c.stdin.forEach { w.write(it); w.newLine() } } }
            launch { p.errorStream.bufferedReader().forEachLine { c.out(it, Tone.ERROR) } }
            p.inputStream.bufferedReader().forEachLine { c.out(it) }
        }
        try { p.waitFor() } catch (e: InterruptedException) { p.destroy(); 130 }
    }
    internal fun capture(line: String) = env(ProcessBuilder(command(line))).redirectErrorStream(true).start().let { val o = it.inputStream.bufferedReader().readText(); it.waitFor(); o }

    /** Debian packages with a newer version (after apt-get update). name → "old → new". */
    suspend fun upgradable(): List<Pair<String, String>> = if (!Flavor.LINUX_DOWNLOADS || !installed()) emptyList() else withContext(Dispatchers.IO) {
        capture("apt list --upgradable 2>/dev/null").lines().mapNotNull { l -> Regex("""^([^/\s]+)/\S+ (\S+) \S+ \[upgradable from: ([^\]]+)]""").find(l)?.destructured?.let { (n, new, old) -> n to "$old → $new" } }
    }
    suspend fun refresh(): Boolean = Flavor.LINUX_DOWNLOADS && installed() && withContext(Dispatchers.IO) { env(ProcessBuilder(command("apt-get update -qq"))).redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 } }

    // ---------- install (F-Droid build) ----------
    private val arch get() = when (android.os.Build.SUPPORTED_ABIS.first()) { "arm64-v8a" -> "arm64v8"; "armeabi-v7a" -> "arm32v7"; "x86_64" -> "amd64"; else -> "i386" }
    /** Debian's official container rootfs (debuerreotype), OCI layout: the layer digest in the manifest is the tarball's SHA-256. */
    private val base get() = "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/dist-$arch/trixie/slim/oci/blobs"

    suspend fun install(c: Ctx): Int {
        if (!Flavor.LINUX_DOWNLOADS) { setupBusybox(); c.ok("BusyBox tools ready (Google Play build: no apt — the F-Droid build has full Debian)"); return 0 }
        if (installed()) return 0.also { c.ok("Debian is already installed · apt update && apt upgrade keeps it current") }
        if (!c.confirm("download Debian 13 (trixie) for ${arch} from Debian's official rootfs (~30 MB)?")) return 1
        return withContext(Dispatchers.IO) {
            val want = runCatching { JSONObject(URL("$base/image-manifest.json").readText()).getJSONArray("layers").getJSONObject(0).getString("digest").removePrefix("sha256:") }
                .getOrElse { c.err("linux-install: can't read the Debian image list (${it.javaClass.simpleName}: ${it.message}) — check the internet connection"); return@withContext 1 }
            val tmp = File(app.cacheDir, "rootfs.tar.gz"); val md = MessageDigest.getInstance("SHA-256")
            c.out("Get:1 $base/rootfs.tar.gz")
            var got = 0L; var shown = 0L
            runCatching { URL("$base/rootfs.tar.gz").openStream().use { i -> tmp.outputStream().use { o -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n); o.write(b, 0, n); got += n; if (got - shown > 5_000_000) { shown = got; c.out("  ${got / 1_000_000} MB") } } } } }
                .onFailure { tmp.delete(); c.err("linux-install: download failed (${it.javaClass.simpleName}: ${it.message})"); return@withContext 1 }
            val sum = md.digest().joinToString("") { "%02x".format(it) }
            if (sum != want) { tmp.delete(); c.err("checksum mismatch — not installed (expected $want, got $sum)"); return@withContext 1 }
            c.out("Verifying SHA-256... OK\nUnpacking…")
            fs.rootfs.mkdirs()
            TarArchiveInputStream(GzipCompressorInputStream(tmp.inputStream().buffered())).use { t ->
                generateSequence { t.nextEntry }.forEach { e ->
                    val f = File(fs.rootfs, e.name); if (!f.canonicalPath.startsWith(fs.rootfs.canonicalPath)) return@forEach  // no path traversal
                    when {
                        e.isDirectory -> f.mkdirs()
                        e.isSymbolicLink -> { f.parentFile?.mkdirs(); runCatching { Os.symlink(e.linkName, f.path) } }
                        e.isLink -> { f.parentFile?.mkdirs(); runCatching { File(fs.rootfs, e.linkName).copyTo(f, true) } }
                        else -> { f.parentFile?.mkdirs(); f.outputStream().use { t.copyTo(it) }; Os.chmod(f.path, e.mode and 0b111_111_111) }
                    }
                }
            }
            tmp.delete()
            File(fs.rootfs, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 9.9.9.9\n")
            CliuiTools.install(app, fs.rootfs)
            c.out("Setting up: apt-get update && apt-get install socat bash-completion man-db less")
            run("apt-get update -q && DEBIAN_FRONTEND=noninteractive apt-get install -y -q socat bash-completion man-db less ca-certificates", c)
            c.ok("Debian 13 installed · apt update · apt install <pkg> · man <cmd>"); 0
        }
    }

    private fun setupBusybox() { if (!busybox.exists()) return; capture("${busybox.path} --list").lines().filter { it.isNotBlank() }.forEach { n -> File(bbBin, n).takeIf { !it.exists() }?.let { runCatching { Os.symlink(busybox.path, it.path) } } } }

    fun register(r: Registry) {
        r.add(
            Simple("linux", "a Debian shell window (Linux commands also work from anywhere)", "linux · then any Debian command; exit returns", window = "linux") { _, c -> if (!installed()) c.dim("Debian not installed — linux-install"); c.dim("Debian GNU/Linux 13 (trixie) · proot on Android ${android.os.Build.VERSION.RELEASE} · no root"); 0 },
            Simple("linux-install", "install / repair the Linux layer") { _, c -> install(c) },
            Simple("cd", "change directory", "cd [dir]") { a, c -> val d = a.firstOrNull() ?: fs.home; val f = fs.real(d); if (!f.isDirectory) 1.also { c.err("cd: $d: No such file or directory") } else { fs.cwd = (if (d.startsWith("/")) d else if (d.startsWith("~")) fs.home + d.drop(1) else "${fs.cwd}/$d").let { p -> File(p).normalize().path }; 0 } },
            Simple("pwd", "print the working directory") { _, c -> c.out(fs.cwd); 0 },
        )
        if (!Flavor.LINUX_DOWNLOADS) r.add(Simple("apt", "packages (not in the Google Play build)", aliases = listOf("apt-get")) { _, c -> c.err("apt is not available in the Google Play build: Google Play does not allow apps to download programs."); c.dim("The F-Droid build of cli-ui has full Debian with apt."); 100 })
    }
}
