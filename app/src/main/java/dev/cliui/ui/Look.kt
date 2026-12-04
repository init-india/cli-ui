package dev.cliui.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.widget.TextView
import dev.cliui.App
import dev.cliui.R
import dev.cliui.core.Tone
import dev.cliui.data.Store
import java.io.File

/**
 * How cli-ui looks, kept the Linux way: one plain text file, ~/.config/cli-ui/look.conf (key = value, # comments).
 * Change it with `look <key> <value>`, `look theme <name>`, or edit it: nano ~/.config/cli-ui/look.conf — it applies
 * within a few seconds. Themes: default (black, a colour for each kind of information, flat keys), green, amber, matrix, paper.
 */
object Look {
    /** Every setting with its meaning — the file is written with these comments. */
    val KEYS = linkedMapOf(
        "theme" to "default · green · amber · matrix · paper (look theme <name> resets the colours below)",
        "bg" to "background colour (#rrggbb or black, navy, paper …)",
        "fg" to "normal text",
        "prompt" to "prompt, bash PS1 style: \\u user · \\h host · \\w folder · \\W last folder · \\t time · \\$ \$",
        "prompt.color" to "prompt colour",
        "input" to "commands you typed",
        "ok" to "success", "warn" to "warnings, missed calls", "error" to "errors", "dim" to "quiet lines", "accent" to "headings",
        "font" to "mono · sans · serif", "size" to "text size, 10–22",
        "bar" to "top bar: fields in order, / starts a new line — time date batt net ram rom sensors alerts call nav adb unlocks todo",
        "bar.time" to "colour", "bar.batt" to "colour", "bar.net" to "colour", "bar.ram" to "colour", "bar.rom" to "colour",
        "bar.sensors" to "colour", "bar.alerts" to "colour", "bar.call" to "colour", "bar.nav" to "colour", "bar.unlocks" to "colour", "bar.todo" to "colour",
        "time.format" to "clock format (Java pattern): HH:mm · EEE d MMM HH:mm · hh:mm a",
        "keys" to "extra keys: buttons (grey keys) · flat (coloured symbols) · off",
        "keys.color" to "colour of flat keys",
        "wallpaper" to "on shows the phone wallpaper behind the text · off",
        "chips" to "tappable words above the prompt: off · answers (only for y/n questions) · on",
        "keyboard" to "plain · strict (hides suggestions on keyboards that ignore the usual flag)",
    )

    private val COMMON = mapOf("font" to "mono", "time.format" to "EEE d MMM HH:mm", "wallpaper" to "off", "chips" to "off", "keyboard" to "plain")
    val THEMES: Map<String, Map<String, String>> = mapOf(
        "green" to COMMON + mapOf("bg" to "#0b0f0c", "fg" to "#c8f7d0", "prompt" to "\\u@\\h:\\w\\$ ", "prompt.color" to "#33ff66", "input" to "#33ff66",
            "ok" to "#78e68c", "warn" to "#ffd34d", "error" to "#ff6363", "dim" to "#7f9c86", "accent" to "#33ff66", "size" to "13",
            "bar" to "batt net ram rom / sensors alerts call nav adb", "keys" to "buttons", "keys.color" to "#33ff66") + bar("#c8f7d0"),
        "default" to COMMON + mapOf("bg" to "#000000", "fg" to "#e6e6e6", "prompt" to "\\$ ", "prompt.color" to "#00e000", "input" to "#00e000",
            "ok" to "#4caf50", "warn" to "#ff9800", "error" to "#f44336", "dim" to "#8a8a8a", "accent" to "#ff9800", "size" to "15",
            "bar" to "time  batt  net / ram  rom / alerts  sensors  call  nav  adb", "keys" to "flat", "keys.color" to "#c62828",
            "bar.time" to "#2196f3", "bar.ram" to "#f44336", "bar.batt" to "#4caf50", "bar.rom" to "#9c27b0", "bar.net" to "#ffeb3b",
            "bar.alerts" to "#ff9800", "bar.sensors" to "#8bc34a", "bar.call" to "#00e5ff", "bar.nav" to "#00e5ff", "bar.unlocks" to "#ff9800", "bar.todo" to "#8bc34a"),
        "amber" to COMMON + mapOf("bg" to "#120c00", "fg" to "#ffb000", "prompt" to "\\u@\\h:\\w\\$ ", "prompt.color" to "#ffcc4d", "input" to "#ffcc4d",
            "ok" to "#ffd27a", "warn" to "#ff7a1a", "error" to "#ff4d4d", "dim" to "#9c7a33", "accent" to "#ffcc4d", "size" to "13",
            "bar" to "batt net ram rom / sensors alerts call nav adb", "keys" to "buttons", "keys.color" to "#ffb000") + bar("#ffb000"),
        "matrix" to COMMON + mapOf("bg" to "#000000", "fg" to "#00ff41", "prompt" to "\\$ ", "prompt.color" to "#00ff41", "input" to "#b3ffc6",
            "ok" to "#00ff41", "warn" to "#d4ff00", "error" to "#ff3b3b", "dim" to "#008f11", "accent" to "#b3ffc6", "size" to "14",
            "bar" to "time batt net / ram rom / alerts sensors call nav", "keys" to "flat", "keys.color" to "#00ff41") + bar("#00ff41"),
        "paper" to COMMON + mapOf("bg" to "#f7f3e8", "fg" to "#202020", "prompt" to "\\w \\$ ", "prompt.color" to "#1565c0", "input" to "#1565c0",
            "ok" to "#2e7d32", "warn" to "#e65100", "error" to "#c62828", "dim" to "#757575", "accent" to "#1565c0", "font" to "mono", "size" to "14",
            "bar" to "time batt net ram rom / alerts sensors call nav adb", "keys" to "flat", "keys.color" to "#1565c0") + bar("#202020"),
    )
    private fun bar(c: String) = listOf("time", "batt", "net", "ram", "rom", "sensors", "alerts", "call", "nav", "unlocks", "todo").associate { "bar.$it" to c }

    private val NAMED = mapOf("black" to "#000000", "green" to "#33ff66", "amber" to "#ffb000", "white" to "#f2f2f2", "blue" to "#2196f3", "red" to "#f44336",
        "grey" to "#9aa0a6", "gray" to "#9aa0a6", "navy" to "#0b1020", "matrix" to "#00ff41", "paper" to "#f7f3e8", "yellow" to "#ffeb3b", "orange" to "#ff9800",
        "purple" to "#9c27b0", "cyan" to "#00e5ff", "pink" to "#e91e63", "lime" to "#8bc34a")
    fun parse(c: String): Int = Color.parseColor(NAMED[c.lowercase()] ?: c)

    /** ~/.config/cli-ui/look.conf — the real folder behind ~ (fs.home is the path the shell shows, /home/user). */
    val file: File get() = File(App.instance.fs.homeDir, ".config/cli-ui/look.conf")
    @Volatile private var values: Map<String, String> = THEMES.getValue("default")
    private var stamp = -1L

    fun get(k: String): String = values[k] ?: THEMES.getValue("default")[k] ?: ""
    fun color(k: String): Int = runCatching { parse(get(k)) }.getOrElse { parse(THEMES.getValue("default")[k] ?: "#ffffff") }

    var bg = 0; var fg = 0; var accent = 0
    var typeface: Typeface = Typeface.MONOSPACE; var size = 13f

    /** Read the file (create it the first time, from the old settings), only if it changed. Returns true when something changed. */
    @Synchronized fun load(s: Store = App.instance.store): Boolean = runCatching { loadFile(s) }.getOrElse {
        // never let a bad or unreadable look.conf stop the app: fall back to the default look
        android.util.Log.w("cli-ui", "look.conf", it); if (bg == 0) { values = THEMES.getValue("default"); bg = color("bg"); fg = color("fg"); accent = color("accent") }; false
    }
    private fun loadFile(s: Store): Boolean {
        val f = file
        if (!f.exists()) {
            val old = KEYS.keys.mapNotNull { k -> s.get("config", "look.$k")?.let { k to it } }.toMap()
            write(THEMES.getValue("default") + ("theme" to "default") + old.filterKeys { it in setOf("wallpaper", "chips", "keyboard") })
        }
        if (s.get("state", "look.v") != "2") {   // v0.22 named the themes differently
            s.put("state", "look.v", "2")
            if (f.exists() && f.readText().contains(Regex("""(?m)^theme\s*=\s*classic"""))) write(THEMES.getValue("default") + ("theme" to "default"))
        }
        if (s.get("state", "look.v") == "2") {   // 0.22.0–0.22.2 wrote a 6-line top bar; use the compact one unless it was changed
            s.put("state", "look.v", "3")
            if (f.exists()) { val t = f.readText(); val old = "bar = time / ram / batt / rom / net / alerts sensors call nav adb / unlocks todo"
                if (old in t) { f.writeText(t.replace(old, "bar = " + THEMES.getValue("default").getValue("bar"))); stamp = -1L } }
        }
        if (f.lastModified() == stamp) return false
        stamp = f.lastModified()
        val read = f.readLines().map { it.substringBefore(" #").trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim().removeSurrounding("\"") }
        values = THEMES.getValue("default") + (THEMES[read["theme"]] ?: emptyMap()) + read
        bg = color("bg"); fg = color("fg"); accent = color("accent"); size = get("size").toFloatOrNull()?.coerceIn(10f, 22f) ?: 13f
        typeface = when (get("font")) { "serif" -> Typeface.SERIF; "sans", "system" -> Typeface.SANS_SERIF; else -> Typeface.MONOSPACE }
        return true
    }

    @Synchronized fun write(v: Map<String, String>) {
        val f = file; f.parentFile?.mkdirs()
        f.writeText(buildString {
            appendLine("# cli-ui look — edit freely; changes apply within a few seconds.  look --help · look theme <name>")
            KEYS.forEach { (k, help) -> v[k]?.let { appendLine("# $help"); appendLine("$k = $it") } }
            v.filterKeys { it !in KEYS }.forEach { (k, x) -> appendLine("$k = $x") }
        })
        stamp = -1L
    }
    fun set(k: String, v: String) { load(); write(values + (k to v)) ; load() }
    fun theme(name: String) { load(); write(THEMES.getValue(name) + ("theme" to name)); load() }
    fun all(): Map<String, String> { load(); return values }

    /** bash PS1 escapes. */
    fun prompt(user: String, host: String, cwd: String, ps1: String = get("prompt")): String {
        val now = java.time.LocalTime.now()
        return ps1.ifEmpty { "\\$ " }.replace("\\u", user).replace("\\h", host).replace("\\w", cwd).replace("\\W", cwd.substringAfterLast('/').ifEmpty { "/" })
            .replace("\\t", "%02d:%02d:%02d".format(now.hour, now.minute, now.second)).replace("\\A", "%02d:%02d".format(now.hour, now.minute)).replace("\\$", "$")
    }

    fun apply(a: Activity, s: Store = App.instance.store) {
        load(s)
        a.findViewById<View>(R.id.root).setBackgroundColor(if (get("wallpaper") == "on") Color.TRANSPARENT else bg)
        a.findViewById<TextView>(R.id.prompt).apply { setTextColor(color("prompt.color")); typeface = Look.typeface; textSize = Look.size }
        a.findViewById<TextView>(R.id.input).apply { setTextColor(color("input")); typeface = Look.typeface; textSize = Look.size }
        a.findViewById<TextView>(R.id.sysbar).apply { setTextColor(fg); typeface = Look.typeface; textSize = (Look.size - 1).coerceAtLeast(10f) }
    }

    fun color(t: Tone) = when (t) {
        Tone.NORMAL -> fg; Tone.INPUT -> color("input"); Tone.ACCENT -> accent; Tone.OK -> color("ok")
        Tone.DIM -> color("dim"); Tone.WARN -> color("warn"); Tone.ERROR -> color("error")
    }
}
