package dev.cliui.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.widget.TextView
import dev.cliui.R
import dev.cliui.core.Tone
import dev.cliui.data.Store

/** `look`: background, text and accent colours, font, size, wallpaper — stored in the config. */
object Look {
    var bg = Color.parseColor("#0b0f0c"); var fg = Color.parseColor("#c8f7d0"); var accent = Color.parseColor("#33ff66")
    var typeface: Typeface = Typeface.MONOSPACE; var size = 13f

    private val NAMED = mapOf("black" to "#000000", "green" to "#33ff66", "amber" to "#ffb000", "white" to "#f2f2f2", "blue" to "#5ad7ff", "red" to "#ff5c5c", "grey" to "#9aa0a6", "navy" to "#0b1020", "matrix" to "#00ff41", "paper" to "#f7f3e8")
    fun parse(c: String) = Color.parseColor(NAMED[c.lowercase()] ?: c)

    fun load(s: Store) {
        bg = runCatching { parse(s.cfg("look.bg")) }.getOrDefault(bg); fg = runCatching { parse(s.cfg("look.fg")) }.getOrDefault(fg)
        accent = runCatching { parse(s.cfg("look.accent")) }.getOrDefault(accent); size = s.cfg("look.size").toFloatOrNull() ?: 13f
        typeface = when (s.cfg("look.font")) { "serif" -> Typeface.SERIF; "sans", "system" -> Typeface.SANS_SERIF; else -> Typeface.MONOSPACE }
    }

    fun apply(a: Activity, s: Store) {
        load(s)
        a.findViewById<View>(R.id.root).setBackgroundColor(if (s.cfg("look.wallpaper") == "on") Color.TRANSPARENT else bg)
        listOf(R.id.prompt, R.id.input, R.id.sysbar).forEach { a.findViewById<TextView>(it).apply { setTextColor(if (it == R.id.prompt) accent else fg); typeface = Look.typeface } }
    }

    fun color(t: Tone) = when (t) {
        Tone.NORMAL -> fg; Tone.INPUT -> accent; Tone.ACCENT -> accent; Tone.OK -> Color.rgb(120, 230, 140)
        Tone.DIM -> Color.argb(150, Color.red(fg), Color.green(fg), Color.blue(fg)); Tone.WARN -> Color.rgb(255, 211, 77); Tone.ERROR -> Color.rgb(255, 99, 99)
    }
}
