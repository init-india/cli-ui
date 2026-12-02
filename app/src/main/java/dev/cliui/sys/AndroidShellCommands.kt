package dev.cliui.sys

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.accessibilityservice.AccessibilityService
import dev.cliui.App
import dev.cliui.core.Ctx
import dev.cliui.core.Lexer
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.Tone

/**
 * Android's own shell commands. With the helper on they run for real as the shell user (exact Android output);
 * without it, each falls back to what a normal app may do, or says plainly that Android doesn't allow it.
 */
object AndroidShellCommands {
    private suspend fun real(c: Ctx, name: String, a: List<String>): Int? = Privileged.run("$name ${a.joinToString(" ") { Lexer.quote(it) }}")?.let { (code, out) -> out.trimEnd().lines().filter { it.isNotEmpty() }.forEach { c.out(it) }; code }
    private fun noHelper(c: Ctx, n: String) = 1.also { c.err("$n: permission denied — Android runs this only for the shell user. Type adb on once (one-time pairing, no root).") }

    suspend fun settingsCmd(a: List<String>, c: Ctx, app: App): Int {
        real(c, "settings", a)?.let { return it }
        val (verb, ns, key) = Triple(a[0], a.getOrNull(1) ?: "", a.getOrNull(2) ?: "")
        val cr = app.contentResolver
        return when (verb) {
            "get" -> { c.out(when (ns) { "system" -> Settings.System.getString(cr, key); "secure" -> Settings.Secure.getString(cr, key); "global" -> Settings.Global.getString(cr, key); else -> null } ?: "null"); 0 }
            "put" -> {
                val v = a.drop(3).joinToString(" ")
                val ok = runCatching { when (ns) { "system" -> Settings.System.putString(cr, key, v); "secure" -> Settings.Secure.putString(cr, key, v); "global" -> Settings.Global.putString(cr, key, v); else -> false } }
                ok.getOrElse { c.err("java.lang.SecurityException: Permission denial: writing to settings requires: ${if (ns == "system") "android.permission.WRITE_SETTINGS (setup)" else "android.permission.WRITE_SECURE_SETTINGS — adb on once"}"); return 1 }
                0
            }
            "list" -> noHelper(c, "settings list")
            else -> 2
        }
    }

    fun register(r: Registry, app: App) {
        r.add(
            Simple("adb", "the elevated helper: adb on | off | status (no root)", "adb on   one-time pairing through Wireless debugging; grants WRITE_SECURE_SETTINGS permanently\nadb off  stop the helper\nAfter a reboot Android drops the session: adb on again (one tap).") { a, c ->
                when (a.firstOrNull()) { "on" -> if (Privileged.enable(c)) 0 else 1; "off" -> { Privileged.disable(); c.out("helper off (granted settings keep working)"); 0 }; else -> { c.out("helper ${if (Privileged.ready()) "running" else "off"} · secure settings ${if (Privileged.hasSecureSettings()) "granted" else "not granted"}"); 0 } }
            },
            Simple("svc", "Android: svc wifi|data|bluetooth|nfc enable|disable · svc power reboot") { a, c -> real(c, "svc", a) ?: noHelper(c, "svc") },
            Simple("cmd", "Android: cmd <service> … (wifi, location, uimode, bluetooth_manager …)") { a, c -> real(c, "cmd", a) ?: noHelper(c, "cmd") },
            Simple("dumpsys", "Android: dumpsys battery|wifi|meminfo|cpuinfo|activity top", comp = { listOf("battery", "wifi", "meminfo", "cpuinfo", "activity", "notification", "appops") }) { a, c ->
                real(c, "dumpsys", a) ?: if (a.firstOrNull() == "battery") { c.exec("upower -i battery") } else noHelper(c, "dumpsys")
            },
            Simple("am", "Android: am start -n pkg/act · am start -a VIEW -d <uri> · am force-stop <pkg>") { a, c ->
                real(c, "am", a)?.let { return@Simple it }
                when (a.firstOrNull()) {
                    "start", "start-activity" -> { val d = a.getOrNull(a.indexOf("-d") + 1)?.takeIf { "-d" in a }; val n = a.getOrNull(a.indexOf("-n") + 1)?.takeIf { "-n" in a }
                        val i = when { d != null -> Intent(Intent.ACTION_VIEW, Uri.parse(d)); n != null -> Intent().setClassName(n.substringBefore('/'), n.substringAfter('/').let { if (it.startsWith(".")) n.substringBefore('/') + it else it }); else -> return@Simple 2 }
                        runCatching { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); 0 }.getOrElse { c.err("Error: ${it.message}"); 1 } }
                    "force-stop", "kill" -> { app.getSystemService(android.app.ActivityManager::class.java).killBackgroundProcesses(a.getOrNull(1) ?: return@Simple 2); c.out("stopped its background work (a full force-stop needs adb on)", Tone.DIM); 0 }
                    else -> 2.also { c.err("usage: am start -n <pkg>/<activity> | am start -a android.intent.action.VIEW -d <uri> | am force-stop <pkg>") }
                }
            },
            Simple("pm", "Android: pm list packages [-3|-s] · pm path · pm uninstall · pm disable-user|enable") { a, c ->
                real(c, "pm", a)?.let { return@Simple it }
                val pm = app.packageManager
                when (a.firstOrNull()) {
                    "list" -> { pm.getInstalledApplications(0).filter { ai -> when { "-3" in a -> ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0; "-s" in a -> ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0; else -> true } }
                        .map { it.packageName }.filter { p -> a.drop(2).filterNot { it.startsWith("-") }.all { it in p } }.sorted().forEach { c.out("package:$it") }; 0 }
                    "path" -> runCatching { c.out("package:${pm.getApplicationInfo(a[1], 0).sourceDir}"); 0 }.getOrElse { 1 }
                    "uninstall" -> c.exec("pkg remove ${a.last()}")
                    else -> noHelper(c, "pm ${a.firstOrNull() ?: ""}")
                }
            },
            Simple("input", "Android: input keyevent POWER|HOME|BACK|RECENTS|VOLUME_UP|VOLUME_DOWN · input text", comp = { listOf("keyevent", "text", "tap") }) { a, c ->
                if (a.firstOrNull() == "keyevent") when (a.getOrNull(1)?.removePrefix("KEYCODE_")) {
                    "POWER", "26", "SLEEP" -> return@Simple c.exec("loginctl lock-session")
                    "HOME", "3" -> { dev.cliui.term.Hub.focus(0); return@Simple 0 }
                    "BACK", "4" -> if (Accessibility.global(AccessibilityService.GLOBAL_ACTION_BACK)) return@Simple 0
                    "RECENTS", "187" -> if (Accessibility.global(AccessibilityService.GLOBAL_ACTION_RECENTS)) return@Simple 0
                    "VOLUME_UP", "24" -> { app.getSystemService(android.media.AudioManager::class.java).adjustVolume(android.media.AudioManager.ADJUST_RAISE, 0); return@Simple 0 }
                    "VOLUME_DOWN", "25" -> { app.getSystemService(android.media.AudioManager::class.java).adjustVolume(android.media.AudioManager.ADJUST_LOWER, 0); return@Simple 0 }
                }
                real(c, "input", a) ?: noHelper(c, "input")
            },
            Simple("screencap", "screenshot to a file (helper)", "screencap -p <file>", aliases = listOf("scrot", "screenshot")) { a, c ->
                val f = a.firstOrNull { !it.startsWith("-") } ?: "/sdcard/Pictures/Screenshots/Screenshot_${System.currentTimeMillis()}.png"
                real(c, "screencap", listOf("-p", f))?.also { if (it == 0) c.ok("saved $f") } ?: noHelper(c, "screencap")
            },
        )
    }
}
