package dev.cliui.sys

import android.bluetooth.BluetoothManager
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.BatteryManager
import dev.cliui.App
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.SubCommand
import dev.cliui.core.Tone

/** Real Linux tool names for phone settings. Each maps onto `set` (and so onto the honest tiers). */
object LinuxSysCommands {
    private fun yes(s: String?) = s?.lowercase() in setOf("on", "1", "true", "yes", "enable", "unblock")

    fun register(r: Registry, app: App) {
        r.add(
            object : SubCommand() {
                override val name = "nmcli"; override val summary = "network: Wi-Fi, mobile data, hotspot (NetworkManager syntax)"
                override val help = "Usage: nmcli [general | radio | dev | con]\n  nmcli radio wifi on|off · nmcli radio wwan on|off · nmcli radio all off\n  nmcli dev · nmcli dev wifi list · nmcli dev wifi connect <SSID> password <PW>\n  nmcli dev wifi hotspot ssid <NAME> password <PW>"
                override val defaultSub = "general"
                override val subs: Map<String, suspend (List<String>, Ctx) -> Int> = mapOf(
                    "general" to { _, c -> val w = app.getSystemService(WifiManager::class.java).isWifiEnabled; c.out("STATE      WIFI     WWAN\n${if (w) "connected " else "          "} ${if (w) "enabled " else "disabled"} ${app.store.let { SettingsCommands.key("data")!!.get(app) }}"); 0 },
                    "radio" to { a, c -> when (a.getOrNull(0)) { "wifi" -> c.exec("set wifi ${a.getOrNull(1) ?: return@to 0.also { c.out(SettingsCommands.key("wifi")!!.get(app)) }}"); "wwan" -> c.exec("set data ${a.getOrNull(1) ?: "on"}"); "all" -> c.exec("set airplane ${if (yes(a.getOrNull(1))) "off" else "on"}"); else -> 2.also { c.err("Error: invalid radio") } } },
                    "dev" to { a, c -> dev(a, c, app) }, "device" to { a, c -> dev(a, c, app) },
                    "con" to { _, c -> c.exec("dumpsys wifi | grep -i ssid") }, "connection" to { _, c -> c.exec("dumpsys wifi | grep -i ssid") },
                )
                override fun complete(args: List<String>) = when (args.size) { 0, 1 -> listOf("radio", "dev", "con", "general"); 2 -> mapOf("radio" to listOf("wifi", "wwan", "all"), "dev" to listOf("wifi", "status"))[args[0]].orEmpty(); else -> listOf("on", "off", "list", "connect", "hotspot") }
            },
            Simple("bluetoothctl", "Bluetooth (its own [bluetooth]# prompt, or one-shot)", "bluetoothctl [power on|off · scan on · devices · pair <dev> · connect <dev> · disconnect · info]", window = "bluetoothctl", comp = { a -> if (a.size <= 1) listOf("power", "scan", "devices", "pair", "connect", "disconnect", "info") else listOf("on", "off") }) { a, c -> bt(a, c, app) },
            Simple("rfkill", "block / unblock radios (all = airplane mode)", "rfkill [list] · rfkill block|unblock all|wifi|bluetooth|wwan|nfc", comp = { a -> if (a.size <= 1) listOf("list", "block", "unblock") else listOf("all", "wifi", "bluetooth", "wwan", "nfc") }) { a, c ->
                when (a.getOrNull(0)) {
                    null, "list" -> { listOf("wlan" to "wifi", "bluetooth" to "bt", "wwan" to "data", "nfc" to "nfc").forEachIndexed { i, (t, k) -> c.out("${i}  ${t.padEnd(10)} ${if (SettingsCommands.key(k)!!.get(app) == "on") "unblocked" else "blocked  "}") }; 0 }
                    "block", "unblock" -> { val on = a[0] == "unblock"; when (val t = a.getOrNull(1) ?: "all") { "all" -> c.exec("set airplane ${if (on) "off" else "on"}"); else -> c.exec("set ${mapOf("wlan" to "wifi", "wifi" to "wifi", "bluetooth" to "bt", "wwan" to "data", "nfc" to "nfc")[t] ?: return@Simple 1.also { c.err("rfkill: invalid identifier: $t") }} ${if (on) "on" else "off"}") } }
                    else -> 2.also { c.err("rfkill: unknown command") }
                }
            },
            Simple("brightnessctl", "screen brightness", "brightnessctl [get | set 40% | set +10% | set 10%-]", comp = { listOf("get", "set") }) { a, c ->
                val cur = SettingsCommands.key("bright")!!.get(app).toIntOrNull() ?: 50
                if (a.firstOrNull() != "set") { c.out("Device 'panel0' of class 'backlight':\n\tCurrent brightness: ${cur * 255 / 100} ($cur%)\n\tMax brightness: 255"); return@Simple 0 }
                val v = a.getOrNull(1) ?: return@Simple 1
                val n = when { v.startsWith("+") -> cur + v.trim('+', '%').toInt(); v.endsWith("-") -> cur - v.trim('-', '%').toInt(); v.endsWith("%") -> v.trimEnd('%').toInt(); else -> v.toInt() * 100 / 255 }
                c.exec("set bright ${n.coerceIn(0, 100)}")
            },
            Simple("amixer", "volumes (ALSA syntax)", "amixer [get|set] Master|Ring|Alarm|Call <N%|mute|unmute>", comp = { a -> if (a.size <= 1) listOf("get", "set") else listOf("Master", "Ring", "Alarm", "Call") }) { a, c ->
                val s = mapOf("master" to "media", "pcm" to "media", "speaker" to "media", "ring" to "ring", "alarm" to "alarm", "call" to "call")[a.getOrNull(1)?.lowercase()] ?: "media"
                when (a.getOrNull(0)) { "set", "sset" -> c.exec("vol $s ${when (val v = a.getOrNull(2)) { "mute", "off" -> "0"; "unmute", "on" -> "40"; null -> "40"; else -> v.trimEnd('%', '+', '-') }}"); else -> c.exec("vol") }
            },
            Simple("timedatectl", "time and time zone", "timedatectl [status | set-timezone <Zone> | set-ntp on|off | list-timezones]", comp = { listOf("status", "set-timezone", "set-ntp", "list-timezones") }) { a, c ->
                when (a.getOrNull(0)) {
                    "set-timezone" -> c.exec("set tz ${a.getOrNull(1) ?: return@Simple 1}")
                    "set-ntp" -> c.exec("set autotime ${a.getOrNull(1) ?: "on"}")
                    "list-timezones" -> { java.util.TimeZone.getAvailableIDs().forEach { c.out(it) }; 0 }
                    else -> { c.out("               Local time: ${java.time.ZonedDateTime.now()}\n                Time zone: ${java.util.TimeZone.getDefault().id}\nSystem clock synchronized: ${SettingsCommands.key("autotime")!!.get(app) == "on"}"); 0 }
                }
            },
            Simple("localectl", "language", "localectl [status | set-locale <lang>]") { a, c -> if (a.firstOrNull() == "set-locale") c.exec("set lang ${a.getOrNull(1) ?: ""}") else { c.out("   System Locale: LANG=${java.util.Locale.getDefault().toLanguageTag().replace('-', '_')}.UTF-8"); 0 } },
            Simple("hostnamectl", "device name (also the hotspot / Bluetooth name)", "hostnamectl [set-hostname NAME]") { a, c -> if (a.firstOrNull() == "set-hostname") { app.store.put("config", "host", a.getOrNull(1) ?: return@Simple 1); c.exec("settings put global device_name ${a[1]}") } else { c.out(" Static hostname: ${app.store.cfg("host")}\nOperating System: Android ${android.os.Build.VERSION.RELEASE} + Debian GNU/Linux 13 (trixie)\n           Model: ${android.os.Build.MODEL}"); 0 } },
            Simple("systemctl", "phone services as units", "systemctl [list-units] · systemctl status|start|stop|enable|disable <unit>\n  units: wifi bluetooth location hotspot nfc mobile-data dnd battery-saver night-light adb\n  systemctl suspend (lock) · reboot · poweroff",
                comp = { a -> if (a.size <= 1) listOf("status", "start", "stop", "enable", "disable", "list-units", "suspend", "reboot", "poweroff") else UNITS.keys.toList() }) { a, c ->
                val verb = a.getOrNull(0) ?: "list-units"; val u = a.getOrNull(1)?.removeSuffix(".service")
                when (verb) {
                    "list-units" -> { UNITS.forEach { (n, k) -> val on = if (k == "adb") Privileged.ready() else SettingsCommands.key(k)?.get(app) == "on"; c.out("${(n + ".service").padEnd(24)} loaded ${if (on) "active   running" else "inactive dead   "}") }; 0 }
                    "suspend" -> c.exec("loginctl lock-session"); "reboot" -> c.exec("reboot"); "poweroff" -> c.exec("poweroff")
                    else -> {
                        val k = UNITS[u] ?: return@Simple 5.also { c.err("Unit ${a.getOrNull(1)}.service could not be found.") }
                        when (verb) {
                            "status", "is-active" -> { val on = if (k == "adb") Privileged.ready() else SettingsCommands.key(k)?.get(app) == "on"; c.out(if (verb == "is-active") (if (on) "active" else "inactive") else "${if (on) "●" else "○"} $u.service\n     Active: ${if (on) "active (running)" else "inactive (dead)"}"); if (on) 0 else 3 }
                            "start", "enable", "restart" -> if (k == "adb") c.exec("adb on") else c.exec("set $k on")
                            "stop", "disable" -> if (k == "adb") c.exec("adb off") else c.exec("set $k off")
                            else -> 1.also { c.err("Unknown command verb $verb.") }
                        }
                    }
                }
            },
            Simple("upower", "battery details", "upower -i battery", aliases = listOf("acpi")) { _, c ->
                val bm = app.getSystemService(BatteryManager::class.java)
                c.out("  percentage:  ${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%\n  state:       ${if (bm.isCharging) "charging" else "discharging"}\n  current:     ${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) / 1000} mA"); 0
            },
            Simple("loginctl", "lock-session locks the phone", "loginctl lock-session") { a, c -> if (a.firstOrNull()?.startsWith("lock") == true) { if (Lock.lockNow(app)) 0 else 1.also { c.out("allow the screen-lock permission once, then try again", Tone.WARN) } } else { c.out("SESSION  UID USER\n      1 1000 ${app.store.cfg("user")}"); 0 } },
            Simple("lock", "lock the phone (double-tap the screen also locks)") { _, c -> c.exec("loginctl lock-session") },
            Simple("reboot", "restart the phone (helper, or Android's power menu)", aliases = listOf("poweroff", "shutdown")) { _, c -> if (!c.confirm("restart / power off the phone?")) 1 else Privileged.run("svc power reboot")?.first ?: run { Accessibility.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG); c.out("→ Android's power menu", Tone.ACCENT); 0 } },
        )
    }

    private val UNITS = linkedMapOf("wifi" to "wifi", "bluetooth" to "bt", "location" to "loc", "hotspot" to "hotspot", "nfc" to "nfc", "mobile-data" to "data", "dnd" to "dnd", "battery-saver" to "saver", "night-light" to "nightlight", "adb" to "adb")

    private suspend fun dev(a: List<String>, c: Ctx, app: App): Int {
        if (a.getOrNull(0) != "wifi") { c.out("DEVICE  TYPE      STATE\nwlan0   wifi      ${SettingsCommands.key("wifi")!!.get(app)}\nrmnet0  gsm       ${SettingsCommands.key("data")!!.get(app)}\nbt0     bluetooth ${SettingsCommands.key("bt")!!.get(app)}"); return 0 }
        return when (a.getOrNull(1)) {
            null, "list" -> { app.getSystemService(WifiManager::class.java).scanResults.sortedByDescending { it.level }.forEach { s -> c.out("${ssid(s).padEnd(24)} ${s.frequency} MHz  ${s.level} dBm  ${if (s.capabilities.contains("WPA")) "WPA" else "open"}") }; 0 }
            "connect" -> { val ssid = a.getOrNull(2) ?: return 1; val pw = a.getOrNull(a.indexOf("password") + 1)?.takeIf { "password" in a }
                Privileged.run("cmd wifi connect-network ${dev.cliui.core.Lexer.quote(ssid)} ${if (pw != null) "wpa2 " + dev.cliui.core.Lexer.quote(pw) else "open"}")?.let { (code, out) -> c.out(out.trim().ifEmpty { "Device 'wlan0' successfully activated with '$ssid'." }); code }
                    ?: run { val s = android.net.wifi.WifiNetworkSuggestion.Builder().setSsid(ssid).apply { if (pw != null) setWpa2Passphrase(pw) }.build(); app.getSystemService(WifiManager::class.java).addNetworkSuggestions(listOf(s)); c.out("saved '$ssid' — Android shows a one-time 'Allow suggested networks?' and joins it when in range"); 0 } }
            "hotspot" -> { val si = a.indexOf("ssid"); val pi = a.indexOf("password"); if (pi > 0) app.store.put("config", "hotspot.pass", a[pi + 1]); if (si > 0) app.store.put("config", "host", a[si + 1]); c.exec("set hotspot on") }
            else -> 2
        }
    }

    @Suppress("DEPRECATION") private fun ssid(s: android.net.wifi.ScanResult) = s.SSID

    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun bt(a: List<String>, c: Ctx, app: App): Int {
        val ad = app.getSystemService(BluetoothManager::class.java).adapter ?: return 1.also { c.err("No default controller available") }
        if (!Perms.need(c, "bluetooth", android.Manifest.permission.BLUETOOTH_CONNECT)) return 1
        return when (a.getOrNull(0)) {
            null -> 0.also { c.dim("Agent registered · help · quit") }
            "power" -> c.exec("set bt ${a.getOrNull(1) ?: "on"}").also { if (it == 0) c.out("Changing power ${a.getOrNull(1)} succeeded") }
            "devices", "paired-devices" -> { ad.bondedDevices.forEach { c.out("Device ${it.address} ${it.name}") }; 0 }
            "scan" -> { if (Perms.need(c, "bluetooth", android.Manifest.permission.BLUETOOTH_SCAN)) { ad.startDiscovery(); c.out("Discovery started — devices appear in 'devices' as they are found") }; 0 }
            "pair" -> { val d = ad.bondedDevices.firstOrNull { it.name?.contains(a.drop(1).joinToString(" "), true) == true } ?: ad.getRemoteDevice(a.getOrNull(1)); d.createBond(); c.out("Attempting to pair with ${d.address}"); 0 }
            "connect", "disconnect" -> { app.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); c.out("Android lets only its own Bluetooth screen connect audio devices — opened it", Tone.ACCENT); 0 }
            "info", "show" -> { c.out("Controller ${ad.address}\n\tName: ${ad.name}\n\tPowered: ${if (ad.isEnabled) "yes" else "no"}\n\tPaired: ${ad.bondedDevices.size}"); 0 }
            else -> 1.also { c.err("Invalid command in menu main: ${a[0]}") }
        }
    }
}
