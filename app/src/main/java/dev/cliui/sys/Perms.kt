package dev.cliui.sys

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import dev.cliui.App
import dev.cliui.core.Ctx
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runtime permissions and Android settings screens, awaited from commands.
 * Android only lets an app ask after it is installed, so setup asks for everything on first open;
 * commands still ask for anything that is missing when they need it.
 */
object Perms {
    data class Result(val granted: Boolean, val blocked: List<String> = emptyList())
    private var waiting: CompletableDeferred<Result>? = null

    /** The main screen, which opens dialogs and settings screens for us (set while it exists). */
    interface Host { fun requestPerms(p: Array<String>); fun openScreen(i: Intent) }
    @Volatile var host: Host? = null

    /**
     * Android 13+ "restricted settings": an APK installed from a browser or file manager (not from a store or
     * F-Droid) can't get SMS, call log, Phone/SMS app, notification access, device admin or usage access until
     * the user taps ⋮ › Allow restricted settings in App info. Android 15 added SMS and the Phone/SMS roles.
     */
    fun sideloaded(): Boolean = Build.VERSION.SDK_INT >= 33 && runCatching {
        App.instance.packageManager.getInstallSourceInfo(App.instance.packageName).packageSource.let {
            it == android.content.pm.PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE || it == android.content.pm.PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE
        }
    }.getOrDefault(false)
    /** null = can't tell. */
    fun restrictedAllowed(): Boolean? = runCatching {
        App.instance.getSystemService(android.app.AppOpsManager::class.java)
            .unsafeCheckOpNoThrow("android:access_restricted_settings", android.os.Process.myUid(), App.instance.packageName) == android.app.AppOpsManager.MODE_ALLOWED
    }.getOrNull()
    fun restricted(): Boolean = sideloaded() && restrictedAllowed() != true

    /** Everything cli-ui uses, asked together in setup (Android shows one dialog per group). */
    val RUNTIME: List<Pair<String, List<String>>> get() = buildList {
        add("Phone calls" to listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS))
        add("Call history" to listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG))
        add("Contacts" to listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS))
        add("SMS" to listOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.RECEIVE_MMS))
        add("Calendar" to listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        add("Location (whereami, nav)" to listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        if (Build.VERSION.SDK_INT >= 33) add("Notifications (cli-ui's own)" to listOf(Manifest.permission.POST_NOTIFICATIONS))
        if (Build.VERSION.SDK_INT >= 31) add("Nearby devices (Bluetooth)" to listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
    }

    fun has(vararg p: String) = p.all { ContextCompat.checkSelfPermission(App.instance, it) == PackageManager.PERMISSION_GRANTED }

    /** Show Android's permission dialogs. blocked = permissions Android will no longer ask for ("Don't allow" twice). */
    suspend fun request(vararg p: String): Result {
        if (has(*p)) return Result(true)
        return launch({ it.requestPerms(arrayOf(*p)) }, Intent(App.instance, PermissionActivity::class.java).putExtra("p", p))
    }

    /** Open an Android screen (role request, settings page) and wait until the user comes back. */
    suspend fun open(i: Intent): Result = launch({ it.openScreen(i) }, Intent(App.instance, PermissionActivity::class.java).putExtra("i", i))

    fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${App.instance.packageName}"))

    private suspend fun launch(viaHost: (Host) -> Unit, fallback: Intent): Result {
        waiting?.complete(Result(false))
        val d = CompletableDeferred<Result>(); waiting = d
        val ok = withContext(Dispatchers.Main) {
            runCatching { host?.let(viaHost) ?: App.instance.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
        if (!ok) { done(Result(false)); return Result(false) }
        if (host == null) {   // the fallback activity: give up if Android never opened it
            withTimeoutOrNull(5_000) { while (!PermissionActivity.started) kotlinx.coroutines.delay(100) } ?: return Result(false).also { done(it) }
        }
        return d.await()
    }

    suspend fun need(c: Ctx, why: String, vararg p: String): Boolean {
        if (has(*p)) return true
        val r = request(*p)
        if (r.granted) return true
        if (r.blocked.isNotEmpty()) {
            c.out("$why: Android won't show the question again — it has to be switched on in cli-ui's permission page.")
            if (c.ask("open it now? [Y/n] ", listOf("y", "n")).trim().lowercase() != "n") { open(appDetails()); if (has(*p)) return true }
        }
        c.err("$why: permission not given — setup, or Android Settings › Apps › cli-ui › Permissions")
        return false
    }
    internal fun done(r: Result) { waiting?.complete(r); waiting = null }
}

/** Invisible activity: shows Android's permission dialog, or opens a settings screen, and reports back when it closes. */
class PermissionActivity : ComponentActivity() {
    companion object { @Volatile var started = false }
    override fun onDestroy() { started = false; super.onDestroy() }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); started = true
        val p = intent.getStringArrayExtra("p")
        @Suppress("DEPRECATION") val target = intent.getParcelableExtra<Intent>("i")
        when {
            p != null -> registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
                val blocked = r.filter { (k, ok) -> !ok && !shouldShowRequestPermissionRationale(k) }.keys.toList()
                Perms.done(Perms.Result(r.isNotEmpty() && r.values.all { it }, blocked)); finish()
            }.also { if (b == null) it.launch(p) }
            target != null -> registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
                Perms.done(Perms.Result(res.resultCode == RESULT_OK)); finish()
            }.also { if (b == null) runCatching { it.launch(target) }.onFailure { Perms.done(Perms.Result(false)); finish() } }
            else -> { Perms.done(Perms.Result(false)); finish() }
        }
    }
}
