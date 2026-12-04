package dev.cliui.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import dev.cliui.App
import dev.cliui.Flavor
import dev.cliui.core.Ctx
import dev.cliui.core.Tone
import dev.cliui.sys.Perms
import dev.cliui.sys.Privileged

/**
 * setup — asks for everything cli-ui needs, in one pass, the first time cli-ui opens.
 * Android does not let an app get permissions while it is being installed; the first open is the earliest moment.
 *   setup          show what is on / off, then ask for what is missing
 *   setup -l       only show the list
 */
object Setup {
    private class Item(val label: String, val done: () -> Boolean, val grant: suspend () -> Unit)

    private fun items(app: App): List<Item> {
        val rm = app.getSystemService(RoleManager::class.java)
        fun role(r: String, label: String) = Item(label, { !rm.isRoleAvailable(r) || rm.isRoleHeld(r) }, { Perms.open(rm.createRequestRoleIntent(r)) })
        fun page(label: String, done: () -> Boolean, i: () -> Intent) = Item(label, done, { Perms.open(i()) })
        val pkg = Uri.parse("package:${app.packageName}")
        return buildList {
            if (Perms.sideloaded()) add(Item("Allow restricted settings — needed for SMS, calls and notifications, because cli-ui was installed from a file, not a store",
                { Perms.restrictedAllowed() ?: true }, {
                    // Android only shows "Allow restricted settings" after a blocked attempt, so try the SMS app role first.
                    Perms.open(rm.createRequestRoleIntent(RoleManager.ROLE_SMS))
                    Perms.open(Perms.appDetails())
                }))
            add(role(RoleManager.ROLE_HOME, "Home screen — cli-ui opens when you press Home"))
            add(role(RoleManager.ROLE_DIALER, "Phone app — calls ring in cli-ui: ans, rej, hold, merge"))
            add(role(RoleManager.ROLE_SMS, "SMS app — read, send and delete SMS"))
            add(Item("Calls, call history, contacts, SMS, calendar, location, Bluetooth", { Perms.RUNTIME.all { Perms.has(*it.second.toTypedArray()) } }, {
                val missing = Perms.RUNTIME.flatMap { it.second }.filterNot { Perms.has(it) }
                val r = Perms.request(*missing.toTypedArray())
                if (r.blocked.isNotEmpty()) Perms.open(Perms.appDetails())
            }))
            add(page("Notification access — alerts, n, WhatsApp replies", { Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners")?.contains(app.packageName) == true }) {
                if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(app, dev.cliui.notify.NotifListener::class.java).flattenToString())
                else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            })
            add(page("Change system settings — brightness, screen timeout, rotation", { Settings.System.canWrite(app) }) { Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg) })
            add(page("Do Not Disturb — dnd, bedtime", { app.getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted }) { Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) })
            add(page("Usage access — ps, top, battery use by app, sec", { usage(app) }) { Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS) })
            add(page("Screen lock — lock and double-tap lock", { dev.cliui.sys.Lock.ready(app) }) { dev.cliui.sys.Lock.enableIntent(app) })
            add(page("Keep running — no battery limits, so calls and alerts arrive", { app.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName) }) {
                if (Perms.has(Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)) Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
                else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            })
            if (Flavor.LINUX_DOWNLOADS) add(Item("Phone storage as folders — ~/storage/dcim, downloads, music… for ls, cp, mv", { dev.cliui.linux.Storage.allowed() }, {
                Perms.open(dev.cliui.linux.Storage.intent(app)); dev.cliui.linux.Storage.link(app)
            }))
            if (Flavor.APK_INSTALLS) add(page("Install apps — pkg install / upgrade apps from F-Droid", { app.packageManager.canRequestPackageInstalls() }) { Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg) })
        }
    }

    /** How many items are still off — shown under the banner. */
    fun missing(app: App) = items(app).count { !it.done() }

    private fun list(c: Ctx, l: List<Item>) = l.forEachIndexed { i, it ->
        if (it.done()) c.ok("  ✓ ${(i + 1).toString().padStart(2)}. ${it.label}") else c.out("  ✗ ${(i + 1).toString().padStart(2)}. ${it.label}", Tone.WARN)
    }

    suspend fun run(c: Ctx, app: App, args: List<String> = emptyList()): Int {
        val l = items(app); val first = app.store.get("state", "setup_done") == null
        app.store.put("state", "setup_done", "1")
        if (first) {
            c.out("Welcome to cli-ui.", Tone.ACCENT)
            c.out("Android only lets an app ask for permissions after it is installed, so cli-ui asks for all of them now, in one go.")
            c.out("Each one opens Android's own screen: allow it, then press Back — the next one follows.")
        }
        c.out("setup", Tone.ACCENT); list(c, l)
        val todo = l.filterNot { it.done() }
        if ("-l" in args) return 0
        if (todo.isEmpty()) { c.ok("Everything is on."); helper(c, first); if (first) c.out("Type help to see how cli-ui works and the command for each everyday job.", Tone.ACCENT); return 0 }
        when (c.ask("${todo.size} to turn on. [Y] all now · [o] one by one · [n] later: ", listOf("y", "o", "n")).trim().lowercase().take(1)) {
            "n" -> { if (first) c.out("Type help to see how cli-ui works.", Tone.ACCENT); return 0 }
            "o" -> for (it in todo) { val v = c.ask("  ${it.label} — [Y/n/q] ", listOf("y", "n", "q")).trim().lowercase(); if (v == "q") break; if (v != "n") { if (it.label.startsWith("Allow restricted")) restrictedHelp(c); it.grant(); if (it.done()) c.ok("  ✓ on") else c.out("  ✗ still off", Tone.WARN) } }
            else -> for (it in todo) {
                c.out("→ ${it.label}", Tone.ACCENT)
                if (it.label.startsWith("Allow restricted")) restrictedHelp(c)
                it.grant()
                if (it.done()) c.ok("  ✓ on") else c.out("  ✗ still off", Tone.WARN)
            }
        }
        c.out(""); list(c, l)
        val left = l.count { !it.done() }
        if (left == 0) c.ok("Everything is on.") else c.dim("$left still off — run setup again any time, or switch them on in Android Settings › Apps › cli-ui.")
        helper(c, first)
        if (first) c.out("Type help to see how cli-ui works and the command for each everyday job.", Tone.ACCENT)
        if (Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")) c.out("Xiaomi/POCO: also allow Autostart for cli-ui (Settings › Apps › cli-ui › Autostart), or calls may not ring here.", Tone.WARN)
        if (Build.MANUFACTURER.lowercase() in setOf("oppo", "oneplus", "realme", "vivo")) c.out("${Build.MANUFACTURER}: also allow cli-ui to run in the background (Settings › Battery › cli-ui), or calls may not ring here.", Tone.WARN)
        return 0
    }

    private fun restrictedHelp(c: Ctx) {
        c.out("  Android protects SMS, calls and notifications for apps installed from a file.")
        c.out("  1. A box may say the setting is restricted — tap OK.")
        c.out("  2. cli-ui's App info opens: tap ⋮ (top right) › Allow restricted settings, confirm with fingerprint or PIN.")
        c.out("  3. Press Back to continue.")
    }

    /** The helper needs Wireless debugging pairing — never part of "all", only offered. */
    private suspend fun helper(c: Ctx, first: Boolean) {
        if (Privileged.ready()) { c.ok("  ✓ helper (Wi-Fi, mobile data, airplane, hotspot switches)"); return }
        if (!first) { c.dim("  optional: adb on — lets cli-ui switch Wi-Fi, mobile data, airplane mode, hotspot (no root)"); return }
        if (c.ask("Optional: set up the helper for Wi-Fi / mobile data / airplane / hotspot switches (no root, needs Wireless debugging)? [y/N] ", listOf("y", "n")).trim().lowercase() == "y") c.exec("adb on")
        else c.dim("  later: adb on")
    }

    private fun usage(app: App): Boolean { val ao = app.getSystemService(android.app.AppOpsManager::class.java); return ao.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName) == android.app.AppOpsManager.MODE_ALLOWED }
}
