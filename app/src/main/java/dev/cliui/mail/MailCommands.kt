package dev.cliui.mail

import dev.cliui.App
import dev.cliui.core.Args
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.SubCommand
import dev.cliui.core.Tone
import dev.cliui.phone.CallLog
import dev.cliui.phone.Compose
import dev.cliui.phone.Contacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Properties
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Session
import javax.mail.Store
import javax.mail.Transport
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import javax.mail.search.FlagTerm

/**
 * Gmail (or any IMAP/SMTP server). Gmail: turn on 2-step verification, create an app password, then `mail login`.
 * Primary inbox only by default (Gmail's X-GM-RAW "category:primary").
 */
object Mail {
    data class Msg(val n: Int, val uid: Long, val from: String, val subject: String, val date: Long, val read: Boolean, val preview: String)
    private var store: Store? = null
    var cache: List<Msg> = emptyList(); private set

    private fun props() = Properties().apply {
        put("mail.store.protocol", "imaps"); put("mail.imaps.host", host("imap")); put("mail.imaps.port", "993")
        put("mail.smtp.host", host("smtp")); put("mail.smtp.port", "587"); put("mail.smtp.auth", "true"); put("mail.smtp.starttls.enable", "true"); put("mail.smtp.starttls.required", "true")
    }
    private fun host(kind: String) = App.instance.store.get("config", "mail.$kind") ?: "$kind.gmail.com"
    fun user() = App.instance.store.get("config", "mail.user")
    private fun pass() = App.instance.vault.get("mail.pass")
    fun reset() { runCatching { store?.close() }; store = null; cache = emptyList() }

    private suspend fun inbox(): Folder = withContext(Dispatchers.IO) {
        val s = store?.takeIf { it.isConnected } ?: Session.getInstance(props()).getStore("imaps").also { it.connect(user(), pass()); store = it }
        s.getFolder("INBOX").also { if (!it.isOpen) it.open(Folder.READ_WRITE) }
    }

    suspend fun list(unread: Boolean, n: Int): List<Msg> = withContext(Dispatchers.IO) {
        val f = inbox()
        val imap = f as com.sun.mail.imap.IMAPFolder
        val msgs: Array<Message> = runCatching { gmRaw(imap, "category:primary" + if (unread) " is:unread" else "").mapNotNull { imap.getMessageByUID(it) }.toTypedArray() }
            .getOrElse { if (unread) f.search(FlagTerm(Flags(Flags.Flag.SEEN), false)) else f.messages }
        msgs.takeLast(n).reversed().mapIndexed { i, m -> Msg(i + 1, (f as com.sun.mail.imap.IMAPFolder).getUID(m), InternetAddress.toString(m.from).substringBefore('<').trim().trim('"').ifEmpty { InternetAddress.toString(m.from) }, m.subject ?: "(no subject)", m.receivedDate?.time ?: 0, m.isSet(Flags.Flag.SEEN), "") }.also { cache = it }
    }

    /** Gmail's own search syntax over IMAP (X-GM-RAW), returning UIDs. */
    @Suppress("UNCHECKED_CAST")
    private fun gmRaw(f: com.sun.mail.imap.IMAPFolder, q: String): List<Long> = f.doCommand { p ->
        p.command("UID SEARCH X-GM-RAW \"${q.replace("\"", "")}\"", null)
            .filterIsInstance<com.sun.mail.imap.protocol.IMAPResponse>().filter { it.keyEquals("SEARCH") }
            .flatMap { r -> generateSequence { r.readAtomString()?.takeIf { it.isNotEmpty() } }.mapNotNull { it.toLongOrNull() }.toList() }
    } as List<Long>

    suspend fun body(uid: Long): Pair<MimeMessage, String> = withContext(Dispatchers.IO) {
        val f = inbox() as com.sun.mail.imap.IMAPFolder; val m = f.getMessageByUID(uid) as MimeMessage
        m.setFlag(Flags.Flag.SEEN, true); m to text(m)
    }
    private fun text(p: javax.mail.Part): String = when {
        p.isMimeType("text/plain") -> p.content as String
        p.isMimeType("text/html") -> (p.content as String).replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ")
        p.isMimeType("multipart/*") -> (p.content as javax.mail.Multipart).let { mp -> (0 until mp.count).map { mp.getBodyPart(it) }.let { parts -> parts.firstOrNull { it.isMimeType("text/plain") }?.let { text(it) } ?: parts.joinToString("\n") { text(it) } } }
        else -> ""
    }

    suspend fun send(to: String, cc: String, subject: String, body: String, inReplyTo: MimeMessage? = null) = withContext(Dispatchers.IO) {
        val s = Session.getInstance(props())
        val m = (inReplyTo?.reply(false) as? MimeMessage ?: MimeMessage(s)).apply {
            setFrom(InternetAddress(user())); setRecipients(Message.RecipientType.TO, InternetAddress.parse(to)); if (cc.isNotBlank()) setRecipients(Message.RecipientType.CC, InternetAddress.parse(cc))
            setSubject(subject); setText(body, "UTF-8")
        }
        Transport.send(m, user(), pass())
    }

    suspend fun delete(uids: List<Long>) = withContext(Dispatchers.IO) { val f = inbox() as com.sun.mail.imap.IMAPFolder; uids.forEach { f.getMessageByUID(it)?.setFlag(Flags.Flag.DELETED, true) }; f.expunge() }
}

object MailCommands {
    private fun emailFor(q: String) = if ('@' in q) q else Contacts.find(q).firstOrNull { it.emails.isNotEmpty() }?.emails?.first()

    val mail = object : SubCommand() {
        override val name = "mail"; override val aliases = listOf("gmail", "email", "neomutt", "mutt"); override val window = "mail"
        override val summary = "email (Gmail Primary): list, read, write, reply, delete"
        override val help = """Usage: mail [ls|read|send|reply|rm|search|drafts|login] …
  mail                    inbox (Primary)
  mail ls [-u] [-n N]     list (-u unread)
  mail read <n>  or  mail <n>
  mail send <to> [-s subject]   write; end with . or CTRL+D, then Send? [Y/n/d]
  echo "text" | mail send amit -s "Hi"   send from a pipe
  mail reply <n> · mail rm <n…> (y/N + fingerprint) · mail search <words> · mail drafts
  mail login              account + app password (stored encrypted in the Android Keystore)
Files: ~/mail/inbox · ~/mail/<n>.eml"""
        override val defaultSub = "ls"
        override val subs: Map<String, suspend (List<String>, Ctx) -> Int> = mapOf(
            "login" to { a, c -> login(a, c) },
            "logout" to { _, c -> App.instance.store.remove("config", "mail.user"); App.instance.vault.remove("mail.pass"); Mail.reset(); c.out("signed out"); 0 },
            "ls" to { a, c -> if (Mail.user() == null && login(emptyList(), c) != 0) 1 else { val o = Args(a); val l = Mail.list(o.has("u"), o.int(20, "n")); l.forEach { m -> c.out("${m.n.toString().padStart(3)} ${if (m.read) " " else "N"} ${CallLog.fmt(m.date)}  ${m.from.take(18).padEnd(18)} ${m.subject}", if (m.read) Tone.NORMAL else Tone.WARN) }; if (l.isEmpty()) c.dim("no mail"); 0 } },
            "read" to { a, c -> val m = Mail.cache.getOrNull((a.firstOrNull()?.toIntOrNull() ?: 0) - 1) ?: return@to 1.also { c.err("mail read <n> — numbers from mail ls") }; val (_, b) = Mail.body(m.uid); c.out("From: ${m.from}\nSubject: ${m.subject}\nDate: ${CallLog.fmt(m.date)}\n", Tone.ACCENT); b.lines().forEach { c.out(it) }; 0 },
            "send" to { a, c ->
                val o = Args(a); val to = emailFor(o.positional.joinToString(" ").ifBlank { c.ask("To: ") }) ?: return@to 1.also { c.err("mail: no email address for that name") }
                val subj = o.str("s") ?: if (c.stdin.isNotEmpty()) "(no subject)" else c.ask("Subject: ")
                val cc = if (c.stdin.isEmpty()) c.ask("Cc (Enter skips): ") else ""
                val body = if (c.stdin.isNotEmpty()) c.stdin.joinToString("\n") else { val r = Compose.write(c); when (r.act) { Compose.Act.CANCEL -> return@to 1.also { c.dim("cancelled") }; Compose.Act.DRAFT -> { App.instance.store.put("maildrafts", App.instance.store.nextId("maildrafts").toString(), "$to\u0000$subj\u0000${r.body}"); c.out("saved to drafts", Tone.WARN); return@to 0 }; else -> r.body } }
                Mail.send(to, cc, subj, body); c.ok("mail: sent to $to · \"$subj\""); 0
            },
            "reply" to { a, c -> val m = Mail.cache.getOrNull((a.firstOrNull()?.toIntOrNull() ?: 0) - 1) ?: return@to 1.also { c.err("mail reply <n>") }; val (orig, _) = Mail.body(m.uid); val r = Compose.write(c); if (r.act != Compose.Act.SEND) 1 else { Mail.send(InternetAddress.toString(orig.replyTo ?: orig.from), "", "Re: ${m.subject.removePrefix("Re: ")}", r.body, orig); c.ok("✓ replied to ${m.from}"); 0 } },
            "rm" to { a, c -> val l = a.flatMap { it.split(',') }.mapNotNull { it.toIntOrNull() }.mapNotNull { Mail.cache.getOrNull(it - 1) }; if (l.isEmpty() || !c.confirm("rm: delete ${l.size} mail(s)?") || !c.authenticate("delete", "Delete mail")) 1 else { Mail.delete(l.map { it.uid }); c.ok("deleted ${l.size}"); 0 } },
            "search" to { a, c -> val q = a.joinToString(" "); val f = Mail.list(false, 200).filter { q.lowercase() in (it.from + it.subject).lowercase() }; f.forEach { m -> c.out("${m.n.toString().padStart(3)}  ${m.from.take(18).padEnd(18)} ${m.subject}") }; if (f.isEmpty()) 1 else 0 },
            "drafts" to { _, c -> val d = App.instance.store.map("maildrafts"); d.entries.forEachIndexed { i, (_, v) -> val p = v.split('\u0000'); c.out("  ${i + 1}  to ${p[0]} · \"${p[1]}\" · ${p[2].take(30)}") }; if (d.isEmpty()) c.dim("no drafts"); 0 },
        )
        /**
         * Sign in once. Gmail does not let other mail programs use your normal password: it needs an "app password"
         * (Google account › Security › 2-Step Verification on › App passwords). It is 16 letters, used only by cli-ui.
         */
        private suspend fun login(a: List<String>, c: Ctx): Int {
            c.out("Sign in to Gmail (once)", Tone.ACCENT)
            val u = (a.firstOrNull() ?: c.ask("Gmail address: ")).trim()
            if ('@' !in u) return 1.also { c.err("mail: that is not an email address") }
            c.out("Gmail needs an app password — a 16-letter password just for cli-ui (your normal password won't work).")
            c.out("Opening Google's App passwords page: make one named cli-ui, copy it, come back.")
            c.out("(If the page says it isn't available, turn on 2-Step Verification first.)")
            if (u.endsWith("@gmail.com") || u.endsWith("@googlemail.com")) runCatching {
                App.instance.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://myaccount.google.com/apppasswords")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            val p = c.ask("App password (paste it here): ", secret = true).replace(" ", "")
            if (p.isBlank()) return 1.also { c.out("not signed in") }
            App.instance.store.put("config", "mail.user", u); App.instance.vault.put("mail.pass", p); Mail.reset()
            c.out("Checking…")
            return runCatching { Mail.list(false, 1) }.fold({ c.ok("✓ signed in as $u"); 0 }) { e ->
                App.instance.store.remove("config", "mail.user"); App.instance.vault.remove("mail.pass"); Mail.reset()
                c.err("mail: Google refused the sign-in (${e.message?.take(80)}) — check the address and the app password"); 1
            }
        }

        override suspend fun fallback(args: List<String>, ctx: Ctx) = if (args[0].toIntOrNull() != null) subs.getValue("read")(args, ctx) else subs.getValue("search")(args, ctx)
    }

    fun register(r: Registry, app: App) { r.add(mail) }
}
