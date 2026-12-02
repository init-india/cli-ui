package dev.cliui.sys

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import dev.cliui.App
import dev.cliui.BuildConfig
import dev.cliui.core.Ctx
import dev.cliui.core.Tone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.system.exitProcess

/** Code that runs as the shell user. Created by Shizuku in its own process. */
class ShellUserService : IShell.Stub() {
    override fun exec(cmd: String): String {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText(); val code = p.waitFor()
        return "$code\n$out"
    }
    override fun destroy() { exitProcess(0) }
}

/**
 * The elevated helper ("adb on"): shell-uid commands without root, via Shizuku started with Wireless debugging.
 * Also grants WRITE_SECURE_SETTINGS once, which keeps working after the helper stops and after reboot.
 * After a reboot Android drops the Wireless-debugging session; the helper must be started again (one tap).
 */
object Privileged {
    @Volatile private var shell: IShell? = null
    @Volatile private var sensors: List<String> = emptyList()

    fun shizukuUp() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun ready() = shell != null
    fun hasSecureSettings() = App.instance.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED
    fun sensorsInUse() = sensors

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(App.instance.packageName, ShellUserService::class.java.name))
            .daemon(false).processNameSuffix("helper").debuggable(BuildConfig.DEBUG).version(BuildConfig.VERSION_CODE)
    }
    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) { shell = IShell.Stub.asInterface(b) }
        override fun onServiceDisconnected(n: ComponentName?) { shell = null }
    }

    /** `adb on`: guide → permission → bind → one-time grant. */
    suspend fun enable(c: Ctx): Boolean {
        if (ready()) return true.also { c.ok("helper already running") }
        if (!shizukuUp()) {
            c.out("One-time setup (no root, Android 11+):", Tone.ACCENT)
            c.out("  1. Install Shizuku (pkg install shizuku) and open it")
            c.out("  2. Settings › Developer options › Wireless debugging › Pair device with pairing code")
            c.out("  3. In Shizuku: Start via Wireless debugging (after a reboot: open Shizuku › Start again)")
            if (App.instance.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api") != null && c.confirm("open Shizuku now?"))
                App.instance.startActivity(App.instance.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            val d = CompletableDeferred<Boolean>()
            val l = Shizuku.OnRequestPermissionResultListener { _, r -> d.complete(r == PackageManager.PERMISSION_GRANTED) }
            Shizuku.addRequestPermissionResultListener(l); Shizuku.requestPermission(7)
            val ok = withTimeoutOrNull(60_000) { d.await() } ?: false; Shizuku.removeRequestPermissionResultListener(l)
            if (!ok) return false.also { c.err("adb: permission refused in Shizuku") }
        }
        withContext(Dispatchers.Main) { Shizuku.bindUserService(args, conn) }
        withTimeoutOrNull(10_000) { while (shell == null) kotlinx.coroutines.delay(100) }
        if (shell == null) return false.also { c.err("adb: helper did not start") }
        if (!hasSecureSettings()) { run("pm grant ${App.instance.packageName} android.permission.WRITE_SECURE_SETTINGS"); c.ok("granted WRITE_SECURE_SETTINGS (kept after reboot)") }
        c.ok("helper on (shell uid) · ADB shows in the top bar · adb off to stop"); startSensorWatch(); return true
    }
    fun disable() { runCatching { Shizuku.unbindUserService(args, conn, true) }; shell = null; sensors = emptyList() }

    /** Run as shell user. Returns exit code and output, or null when the helper is off. */
    suspend fun run(cmd: String): Pair<Int, String>? = withContext(Dispatchers.IO) {
        val r = runCatching { shell?.exec(cmd) }.getOrNull() ?: return@withContext null
        r.substringBefore('\n').toIntOrNull()?.let { it to r.substringAfter('\n') }
    }

    /** Mic / camera / location / screen capture in use, for the top bar (best effort from appops). */
    private fun startSensorWatch() = App.instance.shell.scope.launch {
        while (ready()) {
            val out = run("dumpsys appops --active-only 2>/dev/null || dumpsys appops")?.second.orEmpty()
            val found = mutableListOf<String>(); var pkg = ""
            out.lineSequence().forEach { l ->
                Regex("""Package (\S+):""").find(l)?.let { pkg = it.groupValues[1] }
                listOf("RECORD_AUDIO" to "mic", "CAMERA" to "cam", "FINE_LOCATION" to "loc", "PROJECT_MEDIA" to "screen").forEach { (op, label) -> if (op in l && "Running" in l.substringAfter(op, "")) found += "$label ${pkg.substringAfterLast('.')}" }
            }
            sensors = found.distinct(); kotlinx.coroutines.delay(10_000)
        }
    }
}
