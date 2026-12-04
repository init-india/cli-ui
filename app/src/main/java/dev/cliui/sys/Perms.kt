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

/**
 * Runtime permissions and Android settings screens, awaited from commands.
 * Android only lets an app ask after it is installed, so setup asks for everything on first open;
 * commands still ask for anything that is missing when they need it.
 */
object Perms {
    data class Result(val granted: Boolean, val blocked: List<String> = emptyList())
    private var waiting: CompletableDeferred<Result>? = null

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
        return launch(Intent(App.instance, PermissionActivity::class.java).putExtra("p", p))
    }

    /** Open an Android screen (role request, settings page) and wait until the user comes back. */
    suspend fun open(i: Intent): Result = launch(Intent(App.instance, PermissionActivity::class.java).putExtra("i", i))

    fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${App.instance.packageName}"))

    private suspend fun launch(i: Intent): Result {
        waiting?.complete(Result(false))
        val d = CompletableDeferred<Result>(); waiting = d
        App.instance.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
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
