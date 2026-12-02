package dev.cliui.term

import dev.cliui.core.Fs
import java.io.File

/**
 * Paths as the user sees them (/home/user/…, ~/…, /sys/phone/…) mapped onto the app's private storage.
 * The Linux layer's rootfs lives in files/linux/rootfs; the home folder is files/linux/home, bind-mounted
 * into the rootfs by proot so Debian tools and the launcher see the same files.
 */
class AppFs(private val base: File) : Fs {
    val rootfs = File(base, "linux/rootfs")
    val homeDir = File(base, "linux/home").apply { mkdirs() }
    override val home = "/home/user"
    override var cwd = home

    fun real(path: String): File {
        val abs = when { path.startsWith("/") -> path; path == "~" -> home; path.startsWith("~/") -> home + path.drop(1); else -> "$cwd/$path" }
        val norm = abs.split('/').fold(mutableListOf<String>()) { acc, p -> when (p) { "", "." -> acc; ".." -> acc.apply { removeLastOrNull() }; else -> acc.apply { add(p) } } }.joinToString("/", "/")
        return when {
            norm == home || norm.startsWith("$home/") -> File(homeDir, norm.removePrefix(home))
            else -> File(rootfs, norm)
        }
    }

    /** /sys/phone/<key> writes become settings changes; registered by App. */
    var sysWrite: ((String, String) -> Boolean)? = null
    var sysRead: ((String) -> String?)? = null

    override fun read(path: String): String? {
        sysKey(path)?.let { return sysRead?.invoke(it)?.plus("\n") }
        return real(path).takeIf { it.isFile }?.readText()
    }
    override fun write(path: String, text: String, append: Boolean): Boolean {
        sysKey(path)?.let { return sysWrite?.invoke(it, text.trim()) ?: false }
        val f = real(path); if (isReadOnly(f)) return false
        f.parentFile?.mkdirs(); if (append) f.appendText(text) else f.writeText(text); return true
    }
    override fun list(dir: String): List<String> = real(dir).list()?.toList().orEmpty()
    override fun isDir(path: String) = real(path).isDirectory

    private fun sysKey(path: String) = Regex("^/sys/phone/([a-z_]+)$").find(path.trim())?.groupValues?.get(1)
    /** ~/sms, ~/mail, ~/calls are written by the launcher only. */
    private fun isReadOnly(f: File) = listOf("sms", "mail", "calls").any { f.path.startsWith(File(homeDir, it).path) }
}
