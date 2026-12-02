package dev.cliui.sys

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import dev.cliui.App
import dev.cliui.core.Ctx
import kotlinx.coroutines.CompletableDeferred

/** Ask for runtime permissions the first time a command needs them. */
object Perms {
    private var waiting: CompletableDeferred<Boolean>? = null

    fun has(vararg p: String) = p.all { ContextCompat.checkSelfPermission(App.instance, it) == PackageManager.PERMISSION_GRANTED }

    suspend fun need(c: Ctx, why: String, vararg p: String): Boolean {
        if (has(*p)) return true
        val d = CompletableDeferred<Boolean>(); waiting = d
        App.instance.startActivity(Intent(App.instance, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("p", p))
        val ok = d.await()
        if (!ok) c.err("$why: permission denied — setup, or Android Settings › Apps › cli-ui › Permissions")
        return ok
    }
    internal fun done(ok: Boolean) { waiting?.complete(ok); waiting = null }
}

/** Invisible activity that shows Android's permission dialog and reports back. */
class PermissionActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = intent.getStringArrayExtra("p") ?: run { Perms.done(false); finish(); return }
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> Perms.done(r.values.all { it }); finish() }.launch(p)
    }
}
