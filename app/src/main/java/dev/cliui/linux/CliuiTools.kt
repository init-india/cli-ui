package dev.cliui.linux

import android.system.Os
import dev.cliui.App
import java.io.File

/** Copies the cliui-tools client (assets/cliui-tools) into the rootfs: /usr/lib/cliui/bin, man pages, bash completion, profile.d. */
object CliuiTools {
    private fun esc(s: String) = s.replace("\\", "\\e").replace("-", "\\-").let { if (it.startsWith(".") || it.startsWith("'")) "\\&$it" else it }
    fun troff(c: dev.cliui.core.Command) = buildString {
        append(".TH ${c.name.uppercase()} 1 \"\" \"cli-ui\" \"cli-ui manual\"\n.SH NAME\n${esc(c.name)} \\- ${esc(c.summary)}\n")
        if (c.aliases.isNotEmpty()) append("Also: ${esc(c.aliases.joinToString(", "))}\n")
        append(".SH DESCRIPTION\n.nf\n"); c.help.lines().forEach { append(esc(it)).append('\n') }; append(".fi\n.SH SEE ALSO\n.BR cliui (1)\n")
    }
    fun install(app: App, root: File) {
        fun copy(asset: String, dst: File, exec: Boolean) { dst.parentFile?.mkdirs(); app.assets.open(asset).use { i -> dst.outputStream().use { i.copyTo(it) } }; if (exec) Os.chmod(dst.path, "755".toInt(8)) }
        val base = "cliui-tools"
        val bin = File(root, "usr/lib/cliui/bin")
        copy("$base/cliui", File(bin, "cliui"), true)
        copy("$base/commands", File(root, "usr/lib/cliui/commands"), false)
        // one symlink per phone command, so `sms`, `nmcli`, `pkg` … work inside Debian and in scripts / cron
        app.assets.open("$base/commands").bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { n -> File(bin, n).let { f -> f.delete(); runCatching { Os.symlink("cliui", f.path) } } }
        // a man page for every launcher command, generated from its --help text
        val man = File(root, "usr/share/man/man1").apply { mkdirs() }
        app.registry.all().forEach { c -> File(man, "${c.name}.1").writeText(troff(c)) }
        copy("$base/completion/cliui", File(root, "usr/share/bash-completion/completions/cliui"), false)
        copy("$base/profile.d/cliui.sh", File(root, "etc/profile.d/cliui.sh"), false)
    }
}
