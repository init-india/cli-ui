package dev.cliui.ui

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CompletableDeferred
import java.io.File

/**
 * nano and vim. Full-screen editor with its own key bar above the keyboard.
 * nano: CTRL+O save · CTRL+X exit · CTRL+W search · CTRL+K cut line · CTRL+U paste.
 * vim:  normal mode (i a o O x dd yy p u h j k l 0 $ gg G / n) and : commands (:w :q :wq :x :q! :N :%s/a/b/g).
 */
object Editor {
    private var done: CompletableDeferred<Boolean>? = null
    suspend fun open(c: Context, f: File, modal: Boolean): Boolean {
        val d = CompletableDeferred<Boolean>(); done = d
        c.startActivity(Intent(c, EditorActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("path", f.path).putExtra("vim", modal))
        return d.await()
    }
    internal fun finished(saved: Boolean) { done?.complete(saved); done = null }
}

class EditorActivity : AppCompatActivity() {
    private lateinit var ed: EditText; private lateinit var msg: TextView; private lateinit var file: File
    private var vim = false; private var insert = false; private var dirty = false; private var saved = false
    private var pending = ""; private var yank = ""; private var cmd: String? = null; private var last = ""
    private val undo = ArrayDeque<String>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        file = File(intent.getStringExtra("path")!!); vim = intent.getBooleanExtra("vim", false)
        Look.load(dev.cliui.App.instance.store)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Look.bg); fitsSystemWindows = true }
        val title = TextView(this).apply { text = "${if (vim) "VIM 9.1" else "GNU nano 7.2"}   ${file.name}"; setTextColor(Look.bg); setBackgroundColor(Look.fg); typeface = Typeface.MONOSPACE; setPadding(16, 6, 16, 6) }
        ed = EditText(this).apply { typeface = Typeface.MONOSPACE; textSize = Look.size; setTextColor(Look.fg); background = null; gravity = android.view.Gravity.TOP
            setText(if (file.isFile) file.readText() else ""); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setHorizontallyScrolling(true) }
        msg = TextView(this).apply { typeface = Typeface.MONOSPACE; setTextColor(Look.accent); setPadding(16, 4, 16, 4) }
        val keys = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        (if (vim) listOf("ESC", "i", ":w", ":q", ":wq", ":q!", "dd", "u", "/") else listOf("^O save", "^X exit", "^W find", "^K cut", "^U paste")).forEach { k ->
            keys.addView(Button(this).apply { text = k; isAllCaps = false; textSize = 11f; minHeight = 0; minimumHeight = 0; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); setOnClickListener { keyButton(k) } })
        }
        root.addView(title); root.addView(ed); root.addView(msg); root.addView(keys); setContentView(root)
        ed.addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) { dirty = true } ; override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} })
        dirty = false; undo.add(ed.text.toString())
        ed.setOnKeyListener { _, code, ev -> ev.action == KeyEvent.ACTION_DOWN && onKey(code, ev) }
        if (vim) normal() else msg.text = "^O save · ^X exit · ^W where is · ^K cut · ^U paste"
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (vim) normal() else exitNano() } })
    }

    override fun onDestroy() { super.onDestroy(); if (isFinishing) Editor.finished(saved) }

    private fun save() { file.parentFile?.mkdirs(); file.writeText(ed.text.toString()); dirty = false; saved = true; msg.text = "[ Wrote ${ed.lineCount} lines ]" }
    private fun exitNano() { if (!dirty) { finish(); return }; msg.text = "Save modified buffer? Y/N (^C cancel)"; pending = "save?" }

    private fun keyButton(k: String) = when {
        k.startsWith("^O") -> save(); k.startsWith("^X") -> exitNano(); k.startsWith("^W") -> { pending = "find"; msg.text = "Search: (type, then Enter)" }
        k.startsWith("^K") -> cutLine(); k.startsWith("^U") -> paste()
        k == "ESC" -> normal(); k == "i" -> insertMode(); k.startsWith(":") -> ex(k.drop(1)); k == "dd" -> cutLine(); k == "u" -> undoOne(); k == "/" -> { cmd = "/"; msg.text = "/" }
        else -> Unit
    }

    private fun onKey(code: Int, ev: KeyEvent): Boolean {
        val ch = ev.unicodeChar.toChar()
        if (!vim) {
            if (pending == "save?") { when (ch.lowercaseChar()) { 'y' -> { save(); finish() }; 'n' -> finish(); else -> { pending = ""; msg.text = "" } }; return true }
            if (ev.isCtrlPressed) when (code) { KeyEvent.KEYCODE_O -> save(); KeyEvent.KEYCODE_X -> exitNano(); KeyEvent.KEYCODE_K -> cutLine(); KeyEvent.KEYCODE_U -> paste(); KeyEvent.KEYCODE_W -> { pending = "find"; msg.text = "Search:" }; else -> return false }.also { return true }
            return false
        }
        if (code == KeyEvent.KEYCODE_ESCAPE) { normal(); return true }
        if (insert) return false
        if (cmd != null) { when (code) { KeyEvent.KEYCODE_ENTER -> { val c = cmd!!; cmd = null; if (c.startsWith("/")) { last = c.drop(1); find() } else ex(c) }; KeyEvent.KEYCODE_DEL -> cmd = cmd!!.dropLast(1); else -> if (ch.code != 0) cmd += ch }; if (cmd != null) msg.text = (if (cmd!!.startsWith("/")) "" else ":") + cmd; return true }
        normalKey(ch, code); return true
    }

    private fun lineBounds(): Pair<Int, Int> { val t = ed.text; val p = ed.selectionStart; val s = t.lastIndexOf('\n', p - 1) + 1; val e = t.indexOf('\n', p).let { if (it < 0) t.length else it }; return s to e }
    private fun mark() { undo.add(ed.text.toString()); while (undo.size > 50) undo.removeFirst() }
    private fun normalKey(ch: Char, code: Int) {
        val (s, e) = lineBounds(); val p = ed.selectionStart; val t = ed.text
        val two = pending + ch; pending = ""
        when {
            two == "dd" -> cutLine(); two == "yy" -> { yank = t.substring(s, e) + "\n"; msg.text = "1 line yanked" }; two == "gg" -> ed.setSelection(0)
            ch in "dyg" -> pending = ch.toString()
            ch == 'i' -> insertMode(); ch == 'a' -> { ed.setSelection(minOf(p + 1, e)); insertMode() }; ch == 'A' -> { ed.setSelection(e); insertMode() }; ch == 'I' -> { ed.setSelection(s); insertMode() }
            ch == 'o' -> { mark(); t.insert(e, "\n"); ed.setSelection(e + 1); insertMode() }; ch == 'O' -> { mark(); t.insert(s, "\n"); ed.setSelection(s); insertMode() }
            ch == 'x' -> if (p < e) { mark(); t.delete(p, p + 1) }
            ch == 'p' -> paste(); ch == 'u' -> undoOne()
            ch == 'h' || code == KeyEvent.KEYCODE_DPAD_LEFT -> ed.setSelection(maxOf(s, p - 1)); ch == 'l' || code == KeyEvent.KEYCODE_DPAD_RIGHT -> ed.setSelection(minOf(e, p + 1))
            ch == 'j' || code == KeyEvent.KEYCODE_DPAD_DOWN -> moveLine(+1); ch == 'k' || code == KeyEvent.KEYCODE_DPAD_UP -> moveLine(-1)
            ch == '0' -> ed.setSelection(s); ch == '$' -> ed.setSelection(e); ch == 'G' -> ed.setSelection(t.lastIndexOf('\n') + 1)
            ch == 'n' -> find(); ch == ':' -> { cmd = ""; msg.text = ":" }; ch == '/' -> { cmd = "/"; msg.text = "/" }
        }
    }
    private fun moveLine(d: Int) { val l = ed.layout ?: return; val line = l.getLineForOffset(ed.selectionStart) + d; if (line in 0 until l.lineCount) ed.setSelection(l.getOffsetForHorizontal(line, l.getPrimaryHorizontal(ed.selectionStart))) }
    private fun cutLine() { mark(); val (s, e) = lineBounds(); val t = ed.text; val end = if (e < t.length) e + 1 else e; yank = t.substring(s, end).let { if (it.endsWith("\n")) it else "$it\n" }; t.delete(s, end) }
    private fun paste() { if (yank.isEmpty()) return; mark(); val (_, e) = lineBounds(); val t = ed.text; if (e < t.length) t.insert(e + 1, yank) else t.insert(e, "\n" + yank.removeSuffix("\n")) }
    private fun undoOne() { if (undo.size > 1) { undo.removeLast(); val u = undo.last(); ed.setText(u); ed.setSelection(minOf(ed.selectionStart, u.length)); msg.text = "1 change undone" } else msg.text = "Already at oldest change" }
    private fun find() { val i = ed.text.indexOf(last, ed.selectionStart + 1).let { if (it < 0) ed.text.indexOf(last) else it }; if (i < 0) msg.text = "E486: Pattern not found: $last" else { ed.setSelection(i); msg.text = "/$last" } }
    private fun ex(c: String) {
        when {
            c == "w" -> save(); c.startsWith("w ") -> { file = File(file.parentFile, c.drop(2).trim()); save() }
            c == "wq" || c == "x" -> { save(); finish() }; c == "q" -> if (dirty) msg.text = "E37: No write since last change (add ! to override)" else finish(); c == "q!" -> finish()
            c.toIntOrNull() != null -> { val n = c.toInt(); val off = ed.text.split('\n').take(n - 1).sumOf { it.length + 1 }; ed.setSelection(off.coerceAtMost(ed.text.length)) }
            c.startsWith("%s/") -> { val p = c.removePrefix("%s/").split('/'); if (p.size >= 2) { mark(); val v = ed.text.toString(); ed.setText(if (p.getOrNull(2) == "g") v.replace(p[0], p[1]) else v.replaceFirst(p[0], p[1])) } }
            else -> msg.text = "E492: Not an editor command: $c"
        }
    }
    private fun normal() { insert = false; ed.showSoftInputOnFocus = false; msg.text = "-- NORMAL --  i insert · :wq save+quit · :q! quit" }
    private fun insertMode() { insert = true; ed.showSoftInputOnFocus = true; msg.text = "-- INSERT --  ESC = normal" }
}
