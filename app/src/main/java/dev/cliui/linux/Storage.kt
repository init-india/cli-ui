package dev.cliui.linux

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.system.Os
import dev.cliui.App
import dev.cliui.Flavor
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.sys.Perms
import java.io.File

/**
 * Phone storage as ordinary Linux folders in your home:
 *   ~/storage/dcim  downloads  pictures  music  movies  documents  shared (= the whole phone storage, /sdcard)
 * They are symlinks to /sdcard/…, so ls, cp, mv, rm, grep, wget -P work on them — in cli-ui and in Debian alike.
 * Needs "All files access" (F-Droid build). Google Play does not allow it for this kind of app.
 */
object Storage {
    private val LINKS = linkedMapOf("dcim" to "DCIM", "downloads" to "Download", "pictures" to "Pictures", "music" to "Music",
        "movies" to "Movies", "documents" to "Documents", "shared" to "")

    fun allowed() = Environment.isExternalStorageManager()

    /** Create the links (again) — cheap, safe to call at every start. */
    fun link(app: App): Int {
        if (!allowed()) return 0
        val dir = File(app.fs.homeDir, "storage").apply { mkdirs() }
        var n = 0
        LINKS.forEach { (name, target) ->
            val l = File(dir, name); val t = "/sdcard" + if (target.isEmpty()) "" else "/$target"
            if (runCatching { Os.readlink(l.path) }.getOrNull() == t) return@forEach
            l.delete(); if (runCatching { Os.symlink(t, l.path) }.isSuccess) n++
        }
        return n
    }

    fun intent(app: App) = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${app.packageName}"))

    fun register(r: Registry, app: App) {
        r.add(Simple("storage", "phone storage as folders: ~/storage/dcim, downloads, pictures, music, movies, documents, shared", """Usage: storage
  makes (or repairs) the folders in ~/storage, asking for "All files access" the first time
  then:  ls ~/storage/dcim/Camera · cp ~/storage/downloads/a.pdf ~ · wget -P ~/storage/downloads <url>
         xdg-open ~/storage/pictures/x.jpg · share ~/storage/dcim/Camera/IMG_1.jpg to amit""") { _, c -> setup(app, c) })
    }

    suspend fun setup(app: App, c: Ctx): Int {
        if (!Flavor.LINUX_DOWNLOADS) return 1.also { c.err("storage: the Google Play version can't open phone storage as folders (Play's rules); the F-Droid version can") }
        if (!allowed()) { Perms.open(intent(app)); if (!allowed()) return 1.also { c.err("storage: \"All files access\" was not allowed") } }
        link(app)
        File(app.fs.homeDir, "storage").listFiles()?.sortedBy { it.name }?.forEach { f -> c.out("~/storage/${f.name.padEnd(10)} → ${runCatching { Os.readlink(f.path) }.getOrDefault("?")}") }
        return 0
    }
}
