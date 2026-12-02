package dev.cliui.sys

import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import dev.cliui.App
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.Tone
import dev.cliui.term.AppFs

/**
 * Every setting, with an honest tier (launcher is not a system app):
 *   ✓  direct       normal API + permission granted in setup
 *   ✓+ grant        WRITE_SECURE_SETTINGS, granted once by `adb on`, then works without the helper
 *   ⚡ helper       needs the shell-uid helper running (Android 10+ blocks apps)
 *   ↗  page         Android keeps it for itself: the exact Settings page opens
 */
object SettingsCommands {
    enum class Tier(val sym: String) { DIRECT("✓ "), GRANT("✓+"), HELPER("⚡ "), PAGE("↗ ") }
    class Key(val name: String, val label: String, val tier: Tier, val values: List<String>, val get: (Context) -> String, val set: suspend (Context, String, Ctx) -> Boolean)

    private val ctx get() = App.instance
    private fun on(v: String) = v.lowercase() in setOf("on", "1", "true", "yes", "enable", "enabled")
    private fun sys(k: String, d: Int = 0) = Settings.System.getInt(ctx.contentResolver, k, d)
    private fun sec(k: String, d: Int = 0) = Settings.Secure.getInt(ctx.contentResolver, k, d)
    private fun glob(k: String, d: Int = 0) = Settings.Global.getInt(ctx.contentResolver, k, d)
    private fun page(action: String): suspend (Context, String, Ctx) -> Boolean = { c, _, x -> c.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); x.out("↗ Android opens that settings page — change it there, then home", Tone.ACCENT); true }
    private suspend fun helper(x: Ctx, cmd: String, fallback: String?): Boolean {
        Privileged.run(cmd)?.let { (code, out) -> if (code != 0) x.err(out.trim()); return code == 0 }
        x.out("⚡ needs the helper — adb on (one-time pairing). ${if (fallback != null) "Opening Android's panel instead." else ""}", Tone.WARN)
        fallback?.let { ctx.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        return false
    }
    private fun needWrite(x: Ctx): Boolean { if (Settings.System.canWrite(ctx)) return true; x.out("needs 'Modify system settings' — opening it (once)", Tone.WARN); ctx.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return false }
    private fun needSecure(x: Ctx): Boolean { if (Privileged.hasSecureSettings()) return true; x.err("java.lang.SecurityException: Permission denial: writing to settings requires: android.permission.WRITE_SECURE_SETTINGS\n  → type adb on once (it grants this permanently)"); return false }

    val KEYS: List<Key> = listOf(
        Key("wifi", "Wi-Fi", Tier.HELPER, listOf("on", "off"), { (it.getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled).onoff() }) { _, v, x -> helper(x, "svc wifi ${if (on(v)) "enable" else "disable"}", Settings.Panel.ACTION_WIFI) },
        Key("data", "Mobile data", Tier.HELPER, listOf("on", "off"), { (glob("mobile_data", 1) == 1).onoff() }) { _, v, x -> helper(x, "svc data ${if (on(v)) "enable" else "disable"}", Settings.Panel.ACTION_INTERNET_CONNECTIVITY) },
        Key("airplane", "Airplane mode", Tier.HELPER, listOf("on", "off"), { (glob(Settings.Global.AIRPLANE_MODE_ON) == 1).onoff() }) { _, v, x -> helper(x, "cmd connectivity airplane-mode ${if (on(v)) "enable" else "disable"}", Settings.ACTION_AIRPLANE_MODE_SETTINGS) },
        Key("bt", "Bluetooth", Tier.DIRECT, listOf("on", "off"), { (BluetoothAdapter.getDefaultAdapter()?.isEnabled == true).onoff() }) { c, v, x ->
            if (on(v)) { c.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); x.out("Android asks: Allow cli-ui to turn on Bluetooth? → Allow"); true }
            else helper(x, "cmd bluetooth_manager disable", Settings.ACTION_BLUETOOTH_SETTINGS)
        },
        Key("hotspot", "Wi-Fi hotspot", Tier.HELPER, listOf("on", "off"), { "?" }) { _, v, x -> helper(x, if (on(v)) "cmd wifi start-softap ${App.instance.store.cfg("host")} wpa2 ${App.instance.store.get("config", "hotspot.pass") ?: "changeme123"}" else "cmd wifi stop-softap", Settings.ACTION_WIRELESS_SETTINGS) },
        Key("nfc", "NFC", Tier.HELPER, listOf("on", "off"), { "?" }) { _, v, x -> helper(x, "svc nfc ${if (on(v)) "enable" else "disable"}", Settings.ACTION_NFC_SETTINGS) },
        Key("loc", "Location", Tier.GRANT, listOf("on", "off"), { (sec(Settings.Secure.LOCATION_MODE) != 0).onoff() }) { c, v, x -> if (Privileged.ready()) helper(x, "cmd location set-location-enabled ${on(v)}", null) else needSecure(x) && Settings.Secure.putInt(c.contentResolver, Settings.Secure.LOCATION_MODE, if (on(v)) 3 else 0) },
        Key("bright", "Brightness (0-100 | auto)", Tier.DIRECT, listOf("10", "40", "70", "100", "auto"), { if (sys(Settings.System.SCREEN_BRIGHTNESS_MODE) == 1) "auto" else "${sys(Settings.System.SCREEN_BRIGHTNESS) * 100 / 255}" }) { c, v, x ->
            needWrite(x) && if (v == "auto") Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 1) else { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0); Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v.trimEnd('%').toInt().coerceIn(0, 100) * 255 / 100)) }
        },
        Key("timeout", "Screen timeout", Tier.DIRECT, listOf("15s", "30s", "1m", "2m", "5m", "10m"), { "${sys(Settings.System.SCREEN_OFF_TIMEOUT) / 1000}s" }) { c, v, x -> needWrite(x) && Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, (v.dropLast(1).toInt() * if (v.endsWith("m")) 60_000 else 1000)) },
        Key("rotate", "Auto-rotate", Tier.DIRECT, listOf("on", "off"), { (sys(Settings.System.ACCELEROMETER_ROTATION) == 1).onoff() }) { c, v, x -> needWrite(x) && Settings.System.putInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on(v)) 1 else 0) },
        Key("fontscale", "Font size", Tier.DIRECT, listOf("0.85", "1.0", "1.15", "1.3"), { Settings.System.getFloat(ctx.contentResolver, Settings.System.FONT_SCALE, 1f).toString() }) { c, v, x -> needWrite(x) && Settings.System.putFloat(c.contentResolver, Settings.System.FONT_SCALE, v.toFloat()) },
        Key("torch", "Torch", Tier.DIRECT, listOf("on", "off"), { "?" }) { c, v, _ -> c.getSystemService(CameraManager::class.java).let { m -> m.setTorchMode(m.cameraIdList.first(), on(v)) }; true },
        Key("dnd", "Do not disturb", Tier.DIRECT, listOf("on", "off"), { (ctx.getSystemService(NotificationManager::class.java).currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL).onoff() }) { c, v, x ->
            val nm = c.getSystemService(NotificationManager::class.java)
            if (!nm.isNotificationPolicyAccessGranted) { page(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)(c, v, x); false } else { nm.setInterruptionFilter(if (on(v)) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL); true }
        },
        Key("ringer", "Ring mode", Tier.DIRECT, listOf("normal", "vibrate", "silent"), { when (ctx.getSystemService(AudioManager::class.java).ringerMode) { AudioManager.RINGER_MODE_SILENT -> "silent"; AudioManager.RINGER_MODE_VIBRATE -> "vibrate"; else -> "normal" } }) { c, v, _ -> c.getSystemService(AudioManager::class.java).ringerMode = when (v) { "silent" -> AudioManager.RINGER_MODE_SILENT; "vibrate" -> AudioManager.RINGER_MODE_VIBRATE; else -> AudioManager.RINGER_MODE_NORMAL }; true },
        Key("dark", "Dark theme", Tier.HELPER, listOf("on", "off"), { "?" }) { _, v, x -> helper(x, "cmd uimode night ${if (on(v)) "yes" else "no"}", Settings.ACTION_DISPLAY_SETTINGS) },
        Key("nightlight", "Night light", Tier.GRANT, listOf("on", "off"), { (sec("night_display_activated") == 1).onoff() }) { c, v, x -> needSecure(x) && Settings.Secure.putInt(c.contentResolver, "night_display_activated", if (on(v)) 1 else 0) },
        Key("saver", "Battery saver", Tier.GRANT, listOf("on", "off"), { (glob("low_power") == 1).onoff() }) { c, v, x -> needSecure(x) && Settings.Global.putInt(c.contentResolver, "low_power", if (on(v)) 1 else 0) },
        Key("privdns", "Private DNS", Tier.GRANT, listOf("off", "automatic", "dns.adguard.com", "one.one.one.one"), { Settings.Global.getString(ctx.contentResolver, "private_dns_mode") ?: "automatic" }) { c, v, x ->
            needSecure(x) && when (v) { "off" -> Settings.Global.putString(c.contentResolver, "private_dns_mode", "off"); "automatic" -> Settings.Global.putString(c.contentResolver, "private_dns_mode", "opportunistic"); else -> Settings.Global.putString(c.contentResolver, "private_dns_mode", "hostname") && Settings.Global.putString(c.contentResolver, "private_dns_specifier", v) }
        },
        Key("anim", "Animation speed", Tier.GRANT, listOf("off", "0.5", "1"), { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f).toString() }) { c, v, x -> needSecure(x) && listOf(Settings.Global.ANIMATOR_DURATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE, Settings.Global.WINDOW_ANIMATION_SCALE).all { Settings.Global.putFloat(c.contentResolver, it, if (v == "off") 0f else v.toFloat()) } },
        Key("autotime", "Automatic date & time", Tier.GRANT, listOf("on", "off"), { (glob(Settings.Global.AUTO_TIME) == 1).onoff() }) { c, v, x -> needSecure(x) && Settings.Global.putInt(c.contentResolver, Settings.Global.AUTO_TIME, if (on(v)) 1 else 0) },
        Key("usbdebug", "USB debugging", Tier.GRANT, listOf("on", "off"), { (glob(Settings.Global.ADB_ENABLED) == 1).onoff() }) { c, v, x -> x.authenticate("settings", "Change USB debugging") && needSecure(x) && Settings.Global.putInt(c.contentResolver, Settings.Global.ADB_ENABLED, if (on(v)) 1 else 0) },
        Key("tz", "Time zone", Tier.HELPER, listOf("Asia/Kolkata", "Asia/Dubai", "Europe/London", "UTC"), { java.util.TimeZone.getDefault().id }) { _, v, x -> helper(x, "cmd alarm set-timezone $v", Settings.ACTION_DATE_SETTINGS) },
        Key("lang", "Language", Tier.PAGE, listOf("en", "hi", "kn", "ta"), { java.util.Locale.getDefault().toLanguageTag() }, page(Settings.ACTION_LOCALE_SETTINGS)),
        Key("vpn", "VPN", Tier.PAGE, emptyList(), { "?" }, page(Settings.ACTION_VPN_SETTINGS)),
        Key("sim", "SIM cards, roaming", Tier.PAGE, emptyList(), { "?" }, page(Settings.ACTION_NETWORK_OPERATOR_SETTINGS)),
        Key("screenlock", "Screen lock (PIN / pattern)", Tier.PAGE, emptyList(), { "?" }, page(Settings.ACTION_SECURITY_SETTINGS)),
        Key("fingerprint", "Fingerprint", Tier.PAGE, emptyList(), { "?" }, page(Settings.ACTION_BIOMETRIC_ENROLL)),
        Key("reset", "Factory reset", Tier.PAGE, emptyList(), { "?" }, page(Settings.ACTION_PRIVACY_SETTINGS)),
    )
    private fun Boolean.onoff() = if (this) "on" else "off"
    fun key(n: String) = KEYS.firstOrNull { it.name == n.lowercase() } ?: KEYS.firstOrNull { it.name.startsWith(n.lowercase()) }

    /** /sys/phone/<key>: cat reads, echo writes — the Linux way of `set`. */
    fun mountSys(fs: AppFs, app: App) {
        fs.sysRead = { k -> key(k)?.get?.invoke(app) }
        fs.sysWrite = { k, v -> key(k)?.let { kotlinx.coroutines.runBlocking { app.shell.run("set $k $v"); true } } ?: false }
    }

    fun register(r: Registry, app: App) {
        r.add(
            Simple("set", "change a setting (honest tiers: ✓ ✓+ ⚡ ↗)", "set -l | grep wifi        every setting and how it is applied\nset <key> <value>          e.g. set nightlight on · set bright 40 · set privdns dns.adguard.com\nget <key>                  read one\necho 40 > /sys/phone/bright   the same, the Linux way", window = null, comp = { a -> if (a.size <= 1) KEYS.map { it.name } + "-l" else key(a[0])?.values.orEmpty() }) { a, c ->
                if (a.isEmpty() || a[0] == "-l") {
                    c.dim("✓ works directly   ✓+ after one-time grant (adb on, once)   ⚡ needs the helper   ↗ Android's page opens")
                    KEYS.forEach { k -> c.out("${k.tier.sym} ${k.name.padEnd(11)} ${runCatching { k.get(app) }.getOrDefault("?").padEnd(16)} ${k.label}") }
                    return@Simple 0
                }
                val k = key(a[0]) ?: return@Simple 1.also { c.err("set: no setting '${a[0]}' — set -l") }
                val v = a.drop(1).joinToString(" ").ifBlank { c.ask("${k.label} (${k.values.joinToString(" | ")}): ", k.values) }
                if (k.set(app, v, c)) 0.also { if (k.tier != Tier.PAGE) c.ok("✓ ${k.label} → ${runCatching { k.get(app) }.getOrDefault(v)}") } else 1
            },
            Simple("get", "read a setting", "get <key>", comp = { KEYS.map { it.name } }) { a, c -> val k = key(a.firstOrNull() ?: "") ?: return@Simple 1.also { c.err("get <key> — set -l") }; c.out(k.get(app)); 0 },
            Simple("settings", "Android settings: get/put/list, or open a section", "settings get|put|list system|secure|global <key> [value]   (Android's own command)\nsettings [wifi|bluetooth|display|sound|apps|battery|location|security|about]   opens that page") { a, c ->
                when (a.firstOrNull()) {
                    "get", "put", "list", "delete" -> AndroidShellCommands.settingsCmd(a, c, app)
                    null -> { app.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); 0 }
                    else -> { val act = mapOf("wifi" to Settings.ACTION_WIFI_SETTINGS, "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS, "display" to Settings.ACTION_DISPLAY_SETTINGS, "sound" to Settings.ACTION_SOUND_SETTINGS, "apps" to Settings.ACTION_APPLICATION_SETTINGS, "battery" to Intent.ACTION_POWER_USAGE_SUMMARY, "location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS, "security" to Settings.ACTION_SECURITY_SETTINGS, "about" to Settings.ACTION_DEVICE_INFO_SETTINGS)[a[0]] ?: Settings.ACTION_SETTINGS; app.startActivity(Intent(act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); 0 }
                }
            },
        )
        // quick switches: `wifi off`, `torch on`, `bright 40` … run in place
        KEYS.filter { it.tier != Tier.PAGE }.forEach { k -> if (r.find(k.name) == null) r.add(Simple(k.name, "${k.label} (${k.tier.sym.trim()})", "${k.name} ${k.values.joinToString("|")}", comp = { k.values }) { a, c -> c.exec("set ${k.name} ${a.joinToString(" ")}") }) }
        r.add(Simple("vol", "volume", "vol [media|ring|alarm|call] <0-100>", comp = { listOf("media", "ring", "alarm", "call") }) { a, c ->
            val am = app.getSystemService(AudioManager::class.java)
            val st = mapOf("media" to AudioManager.STREAM_MUSIC, "ring" to AudioManager.STREAM_RING, "alarm" to AudioManager.STREAM_ALARM, "call" to AudioManager.STREAM_VOICE_CALL)
            if (a.isEmpty()) { st.forEach { (n, s) -> c.out("$n ${am.getStreamVolume(s) * 100 / am.getStreamMaxVolume(s)}%") }; return@Simple 0 }
            val s = st[a[0]] ?: AudioManager.STREAM_MUSIC; val v = (if (a[0] in st) a.getOrNull(1) else a[0])?.trimEnd('%')?.toIntOrNull() ?: return@Simple 1
            am.setStreamVolume(s, v.coerceIn(0, 100) * am.getStreamMaxVolume(s) / 100, 0); c.ok("${a[0].takeIf { it in st } ?: "media"} volume $v%"); 0
        })
    }
}
