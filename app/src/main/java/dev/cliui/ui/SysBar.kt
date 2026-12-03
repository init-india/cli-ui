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
 * The fixed top bar. Line 1: battery, network, RAM, storage. Line 2: sensors in use (from the helper,
 * when on), alert symbols ☎ ✉ wa @ 🔔, a running call, navigation, ADB. Never cleared, never scrolls.
 */
object SysBar {
    fun render(c: Context): String {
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
        val line1 = "BATT $pct%${if (chg) "⚡" else ""} $bars  NET $net  RAM ${gb(mi.totalMem - mi.availMem)}/${gb(mi.totalMem)}  ROM ${gb(st.availableBytes)} free"
        val inUse = Privileged.sensorsInUse()
        val alerts = Alerts.symbols()
        val call = Calls.active().firstOrNull()?.let { "☎ ${it.name} ${it.elapsed()}" }
        val nav = dev.cliui.nav.Navigator.statusLine()
        val line2 = listOfNotNull(if (inUse.isEmpty()) "● sensors idle" else inUse.joinToString("  ") { "● $it" }, alerts.ifEmpty { "no alerts" }, call, nav, if (Privileged.ready()) "ADB" else null).joinToString("  ")
        return "$line1\n$line2"
    }
    private fun gb(b: Long) = "%.1fG".format(b / 1e9)
}
