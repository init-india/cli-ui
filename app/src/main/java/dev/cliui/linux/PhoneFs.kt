package dev.cliui.linux

import dev.cliui.App
import dev.cliui.core.Ctx
import dev.cliui.phone.CallLog
import dev.cliui.phone.Contacts
import dev.cliui.phone.Sms
import dev.cliui.term.Hub
import java.io.File

/**
 * Your phone data as plain files in the Linux home, so any Debian tool works on them:
 *   ~/sms/<name>   ~/calls   ~/contacts   ~/mail/inbox
 * Written only after you unlock that app in this session (same fingerprint as opening it), and removed when the phone locks.
 */
object PhoneFs {
    private val SCOPES = mapOf("sms" to "sms", "calls" to "call", "contacts" to "contacts", "mail" to "mail")

    fun start(app: App) { /* files are produced on demand by ensure(); nothing runs in the background */ }

    /** Before a Linux command touches ~/sms, ~/calls … ask for the fingerprint once, then write fresh files. */
    suspend fun ensure(argv: List<String>, c: Ctx): Boolean {
        val home = App.instance.fs.home
        val wants = SCOPES.filterKeys { k -> argv.any { a -> a.contains("~/$k") || a.contains("$home/$k") || ((a == "~" || a == home || a == ".") && argv.any { it.startsWith("-r") || it == "-R" }) } }
        for ((dir, scope) in wants) {
            if (!c.authenticate(scope, "Read your ${if (dir == "calls") "call log" else dir} from Linux")) { c.err("Permission denied (fingerprint needed)"); return false }
            sync(dir)
        }
        return true
    }

    fun sync(dir: String) {
        val h = App.instance.fs.homeDir
        when (dir) {
            "sms" -> { val d = File(h, "sms").apply { deleteRecursively(); mkdirs() }; Sms.all().groupBy { it.who }.forEach { (who, l) -> File(d, who.lowercase().replace(Regex("[^a-z0-9+]+"), "-").trim('-').ifEmpty { "unknown" }).writeText(l.sortedBy { it.date }.joinToString("") { "${CallLog.fmt(it.date)} ${if (it.incoming) "<" else ">"} ${it.body.replace('\n', ' ')}\n" }) } }
            "calls" -> File(h, "calls").writeText(CallLog.rows().reversed().joinToString("") { "${CallLog.fmt(it.time)}  ${it.type.padEnd(8)} ${it.name.padEnd(18)} ${it.seconds}s\n" })
            "contacts" -> File(h, "contacts").writeText(Contacts.all().joinToString("") { "${it.name}\t${it.phones.firstOrNull() ?: ""}\t${it.emails.firstOrNull() ?: "-"}\n" })
            "mail" -> { val d = File(h, "mail").apply { mkdirs() }; File(d, "inbox").writeText(dev.cliui.mail.Mail.cache.joinToString("") { "${it.n.toString().padStart(3)} ${if (it.read) " " else "N"} ${CallLog.fmt(it.date)}  ${it.from.padEnd(18)} ${it.subject}\n" }) }
        }
    }

    /** Called when the phone locks. */
    fun wipe() { val h = App.instance.fs.homeDir; listOf("sms", "mail").forEach { File(h, it).deleteRecursively() }; File(h, "calls").delete() }
}
