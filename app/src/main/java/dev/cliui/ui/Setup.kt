package dev.cliui.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import dev.cliui.App
import dev.cliui.core.Ctx
import dev.cliui.core.Tone
import dev.cliui.sys.Privileged

/** `setup`: one item at a time, each opens exactly the Android screen that grants it. */
object Setup {
    suspend fun run(c: Ctx, app: App): Int {
        val rm = app.getSystemService(RoleManager::class.java)
        val steps: List<Triple<String, () -> Boolean, suspend () -> Unit>> = listOf(
            Triple("Home screen (this terminal is your launcher)", { rm.isRoleHeld(RoleManager.ROLE_HOME) }, { open(app, rm.createRequestRoleIntent(RoleManager.ROLE_HOME)) }),
            Triple("Phone app (answer / reject / hold / merge from the terminal)", { rm.isRoleHeld(RoleManager.ROLE_DIALER) }, { open(app, rm.createRequestRoleIntent(RoleManager.ROLE_DIALER)) }),
            Triple("SMS app (read, send, delete SMS)", { rm.isRoleHeld(RoleManager.ROLE_SMS) }, { open(app, rm.createRequestRoleIntent(RoleManager.ROLE_SMS)) }),
            Triple("Notification access (alerts, n, WhatsApp replies)", { Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners")?.contains(app.packageName) == true }, { open(app, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }),
            Triple("Modify system settings (brightness, timeout, rotate, ringtone)", { Settings.System.canWrite(app) }, { open(app, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${app.packageName}"))) }),
            Triple("Do Not Disturb access (dnd, bedtime)", { app.getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted }, { open(app, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }),
            Triple("Usage access (ps, top, battery by app, sec)", { usage(app) }, { open(app, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }),
            Triple("Screen lock for loginctl lock-session / double-tap", { dev.cliui.sys.Lock.ready(app) }, { open(app, dev.cliui.sys.Lock.enableIntent(app)) }),
            Triple("Optional helper: adb on (Wifi/data/airplane/hotspot, svc, pm…) — no root", { Privileged.ready() }, { c.exec("adb on"); Unit }),
        )
        c.out("setup — each line opens the Android screen that grants it", Tone.ACCENT)
        for ((i, s) in steps.withIndex()) {
            val (label, done, act) = s
            if (done()) { c.ok("✓ ${i + 1}. $label"); continue }
            val v = c.ask("  ${i + 1}. $label — grant now? [Y/n/q] ", listOf("y", "n", "q")).trim().lowercase()
            if (v == "q") break; if (v != "n") act()
        }
        c.out("runtime permissions (calls, SMS, contacts, location…) are asked the first time a command needs them", Tone.DIM)
        if (android.os.Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")) c.out("Xiaomi/POCO: also turn on Developer options › USB debugging (Security settings) for the helper", Tone.WARN)
        if (android.os.Build.MANUFACTURER.lowercase() in setOf("oppo", "oneplus", "realme")) c.out("OPPO/OnePlus/realme: turn off Developer options › Disable permission monitoring for the helper", Tone.WARN)
        return 0
    }
    private fun open(app: App, i: Intent) { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    private fun usage(app: App): Boolean { val ao = app.getSystemService(android.app.AppOpsManager::class.java); return ao.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName) == android.app.AppOpsManager.MODE_ALLOWED }
}
