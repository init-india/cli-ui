package dev.cliui.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import dev.cliui.notify.Alerts
import dev.cliui.phone.Calls
import dev.cliui.sys.Privileged

/**
 * The fixed top bar — never cleared, never scrolls. Which fields, their order and colours come from look.conf:
 *   bar = batt net ram rom / sensors alerts call nav adb      (/ starts a new line)
 * Fields: time date batt net ram rom sensors alerts call nav adb unlocks todo. Empty fields (no call, no nav) drop out.
 */
object SysBar {
    fun render(c: Context): CharSequence {
        val fields = fields(c)
        val out = android.text.SpannableStringBuilder()
        Look.get("bar").ifBlank { "batt net ram rom / sensors alerts call nav adb" }.split('/').forEach { line ->
            val parts = line.trim().split(Regex("\\s+")).mapNotNull { k -> fields[k]?.takeIf { it.isNotEmpty() }?.let { k to it } }
            if (parts.isEmpty()) return@forEach
            if (out.isNotEmpty()) out.append('\n')
            parts.forEachIndexed { i, (k, text) ->
                if (i > 0) out.append("  ")
                val st = out.length; out.append(text)
                out.setSpan(android.text.style.ForegroundColorSpan(Look.color("bar.${if (k == "date") "time" else k}")), st, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return out
    }

    private fun fields(c: Context): Map<String, String> {
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val pct = b?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100) } ?: 0
        val chg = (b?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING)
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val net = when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            else -> "net"
        }
        val mi = ActivityManager.MemoryInfo().also { c.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val st = StatFs(Environment.getDataDirectory().path)
        val bars = "█".repeat(pct / 25) + "░".repeat(4 - pct / 25)
        val inUse = Privileged.sensorsInUse()
        val now = java.time.LocalDateTime.now()
        val todo = runCatching { java.io.File(dev.cliui.App.instance.fs.home, "todo.txt").readLines().count { it.isNotBlank() && !it.startsWith("x ") } }.getOrDefault(0)
        return mapOf(
            "time" to runCatching { now.format(java.time.format.DateTimeFormatter.ofPattern(Look.get("time.format"), java.util.Locale.getDefault())) }.getOrDefault(now.toString()),
            "date" to now.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.getDefault())),
            "batt" to "BATT $pct%${if (chg) "⚡" else ""} $bars",
            "net" to "NET $net",
            "ram" to "RAM ${gb(mi.totalMem - mi.availMem)}/${gb(mi.totalMem)}",
            "rom" to "ROM ${gb(st.availableBytes)} free",
            "sensors" to if (inUse.isEmpty()) "● sensors idle" else inUse.joinToString("  ") { "● $it" },
            "alerts" to Alerts.symbols().ifEmpty { "no alerts" },
            "call" to (Calls.active().firstOrNull()?.let { "☎ ${it.name} ${it.elapsed()}" } ?: ""),
            "nav" to (dev.cliui.nav.Navigator.statusLine() ?: ""),
            "adb" to if (Privileged.ready()) "ADB" else "",
            "unlocks" to Unlocks.line(),
            "todo" to if (todo > 0) "todo $todo" else "",
        )
    }
    private fun gb(b: Long) = "%.1fG".format(b / 1e9)
}

/** Unlocks today (like T-UI): counted when the screen is unlocked while cli-ui runs. */
object Unlocks {
    fun record() {
        val s = dev.cliui.App.instance.store; val day = java.time.LocalDate.now().toString()
        val n = if (s.get("state", "unlocks.day") == day) (s.get("state", "unlocks.n")?.toIntOrNull() ?: 0) + 1 else 1
        s.put("state", "unlocks.day", day); s.put("state", "unlocks.n", n.toString())
        s.put("state", "unlocks.last", java.time.LocalTime.now().withNano(0).withSecond(0).toString())
    }
    fun line(): String {
        val s = dev.cliui.App.instance.store
        if (s.get("state", "unlocks.day") != java.time.LocalDate.now().toString()) return "unlocked 0 times today"
        return "unlocked ${s.get("state", "unlocks.n")} times today · last ${s.get("state", "unlocks.last")}"
    }
}
