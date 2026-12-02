package dev.cliui.sys

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import dev.cliui.App
import dev.cliui.term.Hub

/** Device admin with only the "force-lock" policy. */
class LockAdmin : DeviceAdminReceiver()

/** loginctl lock-session · double-tap. Unlocking is always Android's own lock screen (fingerprint / PIN). */
object Lock {
    private fun admin(c: Context) = ComponentName(c, LockAdmin::class.java)
    fun ready(c: Context) = c.getSystemService(DevicePolicyManager::class.java).isAdminActive(admin(c)) || Accessibility.connected()
    fun enableIntent(c: Context) = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin(c)).putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Lets `lock` and double-tap lock the screen. Nothing else.")
    fun lockNow(c: Context): Boolean {
        Hub.unlocked.clear()   // sms / mail / … ask for the fingerprint again
        dev.cliui.linux.PhoneFs.wipe()
        if (Accessibility.lock()) return true
        val dpm = c.getSystemService(DevicePolicyManager::class.java)
        if (dpm.isAdminActive(admin(c))) { dpm.lockNow(); return true }
        c.startActivity(enableIntent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return false
    }
}

/** Flavour-specific accessibility bridge (F-Droid build has a real one; Play build has none). */
object Accessibility {
    var impl: AccessibilityBridge? = null
    fun connected() = impl?.connected() == true
    fun lock() = impl?.lock() == true
    fun global(action: Int) = impl?.global(action) == true
}
interface AccessibilityBridge { fun connected(): Boolean; fun lock(): Boolean; fun global(action: Int): Boolean }

class BootReceiver : BroadcastReceiver() {
    /** Starting the process is enough: App.onCreate sources ~/.bashrc and starts cron (@reboot lines run). */
    override fun onReceive(c: Context, i: Intent) { App.instance.hashCode() }
}
