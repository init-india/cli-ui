package dev.cliui.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Small JSON-file store in the app's private files dir (never world-readable, excluded from backup).
 * Sections: aliases, functions, config, drafts, notes, history, secrets (already vault-encrypted).
 */
class Store(context: Context) {
    private val file = File(context.filesDir, "store.json")
    private val root: JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }

    @Synchronized private fun section(name: String): JSONObject =
        root.optJSONObject(name) ?: JSONObject().also { root.put(name, it) }

    @Synchronized fun save() {
        val tmp = File(file.parentFile, "store.json.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file) // atomic replace
    }

    // ---- generic string maps ----
    @Synchronized fun map(sec: String): Map<String, String> {
        val o = section(sec)
        return o.keys().asSequence().associateWith { o.getString(it) }.toSortedMap()
    }
    @Synchronized fun get(sec: String, key: String): String? = section(sec).optString(key, "").ifEmpty { null }
    @Synchronized fun put(sec: String, key: String, value: String) { section(sec).put(key, value); save() }
    @Synchronized fun remove(sec: String, key: String): Boolean {
        val had = section(sec).has(key); section(sec).remove(key); save(); return had
    }

    // ---- config with defaults ----
    fun cfg(key: String): String = get("config", key) ?: DEFAULTS[key] ?: ""
    fun cfgOn(key: String) = cfg(key).lowercase() in setOf("on", "true", "1", "yes")

    // ---- id-keyed lists (drafts, notes) ----
    @Synchronized fun nextId(sec: String): Int {
        val ids = section(sec).keys().asSequence().mapNotNull { it.toIntOrNull() }
        return (ids.maxOrNull() ?: 0) + 1
    }

    // ---- history ----
    @Synchronized fun history(): List<String> {
        val a = root.optJSONArray("history") ?: return emptyList()
        return List(a.length()) { a.getString(it) }
    }
    @Synchronized fun addHistory(line: String) {
        if (!cfgOn("history")) return
        val a = root.optJSONArray("history") ?: JSONArray().also { root.put("history", it) }
        if (a.length() > 0 && a.getString(a.length() - 1) == line) return
        a.put(line)
        while (a.length() > 500) a.remove(0)
        save()
    }
    @Synchronized fun clearHistory() { root.put("history", JSONArray()); save() }

    companion object {
        val DEFAULTS = mapOf(
            "user" to "user",
            "host" to "pixel",
            "confirm" to "on",        // y/N before deleting; sending always ends with Send? [Y/n/d]
            "history" to "on",
            "look.bg" to "#0b0f0c", "look.fg" to "#c8f7d0", "look.accent" to "#33ff66",
            "look.font" to "monospace", "look.size" to "13", "look.wallpaper" to "off", "look.chips" to "off", "look.keyboard" to "plain",
            "ui.menus" to "on",       // numbered beginner menus next to the Linux grammar
            "linux.mirror" to "https://deb.debian.org/debian",
            "fdroid.repos" to "https://f-droid.org/repo,https://apt.izzysoft.de/fdroid/repo",
            "route.server" to "https://valhalla1.openstreetmap.de",
            "geocode.server" to "https://photon.komoot.io",
        )
    }
}
