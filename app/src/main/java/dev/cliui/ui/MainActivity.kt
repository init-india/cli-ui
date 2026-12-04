package dev.cliui.ui

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.cliui.App
import dev.cliui.R
import dev.cliui.core.Completion
import dev.cliui.core.Lexer
import dev.cliui.core.SubCommand
import dev.cliui.core.Tone
import dev.cliui.sys.Lock
import dev.cliui.term.Hub
import dev.cliui.term.Line
import dev.cliui.term.WinCtx
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The only screen. Fixed system bar on top, the current window in the middle, window tabs, the prompt,
 * and two always-visible rows of keys: ESC / - _ ↑ ~ ⏎  and  TAB CTRL ALT ← ↓ → |
 */
class MainActivity : AppCompatActivity(), dev.cliui.sys.Perms.Host {
    // Permission dialogs and Android settings screens open from here and report back to Perms (setup, commands).
    private val permLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val blocked = r.filter { (k, ok) -> !ok && !shouldShowRequestPermissionRationale(k) }.keys.toList()
        dev.cliui.sys.Perms.done(dev.cliui.sys.Perms.Result(r.isNotEmpty() && r.values.all { it }, blocked))
    }
    private val screenLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        dev.cliui.sys.Perms.done(dev.cliui.sys.Perms.Result(it.resultCode == RESULT_OK))
    }
    override fun requestPerms(p: Array<String>) = permLauncher.launch(p)
    override fun openScreen(i: android.content.Intent) = screenLauncher.launch(i)

    private val app get() = App.instance
    private lateinit var lines: RecyclerView
    private lateinit var input: EditText
    private lateinit var prompt: TextView
    private lateinit var sysbar: TextView
    private lateinit var chips: LinearLayout
    private lateinit var tabs: LinearLayout
    private val adapter = LinesAdapter()
    private val completion by lazy { Completion(app.registry, app.shell) { app.firstWords() } }
    private var ctrl = false; private var alt = false; private var tmux = false
    private var histPos = -1

    @SuppressLint("ClickableViewAccessibility")
    override fun onDestroy() { if (dev.cliui.sys.Perms.host === this) dev.cliui.sys.Perms.host = null; super.onDestroy() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dev.cliui.sys.Perms.host = this
        setContentView(R.layout.activity_main)
        lines = findViewById(R.id.lines); input = findViewById(R.id.input); prompt = findViewById(R.id.prompt)
        prompt.maxWidth = (resources.displayMetrics.widthPixels * 0.6).toInt()   // the typing area never gets squeezed out
        sysbar = findViewById(R.id.sysbar); chips = findViewById(R.id.chips); tabs = findViewById(R.id.tabs)
        lines.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        lines.adapter = adapter
        Look.apply(this, app.store)

        if (Hub.wins[0].lines.isEmpty()) banner()
        Hub.onChange = { runOnUiThread { refresh() } }
        Hub.biometric = { reason -> withContext(kotlinx.coroutines.Dispatchers.Main) { biometric(reason) } }

        input.setOnEditorActionListener { _, id, ev -> if (id == EditorInfo.IME_ACTION_SEND || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { enter(); true } else false }
        input.setOnKeyListener { _, code, ev -> if (ev.action == KeyEvent.ACTION_DOWN) hardKey(code, ev) else false }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { if (!tmux) suggest() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { if (tmux && !s.isNullOrEmpty()) { tmux = false; val k = s.last(); input.setText(""); tmuxKey(k) } else if (ctrl && !s.isNullOrEmpty() && b == 0 && c == 1) { ctrl = false; val k = s[a]; input.setText(s.removeRange(a, a + 1)); ctrlKey(k) } }
        })
        buildKeys()

        // double-tap on empty screen = lock (Android's own lock screen asks fingerprint / PIN to unlock)
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean { Lock.lockNow(this@MainActivity); return true }
        })
        lines.setOnTouchListener { _, e -> gd.onTouchEvent(e); false }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (Hub.cur != 0) Hub.background() }
        })
        handleIntent(intent)
        lifecycleScope.launch { while (true) {
            runCatching {
                if (Look.load()) { Look.apply(this@MainActivity); buildKeys(); adapter.notifyDataSetChanged(); refresh() }   // look.conf edited
                sysbar.text = SysBar.render(this@MainActivity)
            }.onFailure { android.util.Log.w("cli-ui", "top bar", it) }
            delay(3000)
        } }
        refresh()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    /** dial / sms / share intents arrive here because we are the default Phone and SMS app and a share target. */
    private fun handleIntent(i: Intent?) {
        i ?: return
        val data = i.data?.schemeSpecificPart
        when (i.action) {
            Intent.ACTION_DIAL -> input.setText(if (data != null) "call $data" else "call ")
            Intent.ACTION_SENDTO -> input.setText("sms send ${data?.removePrefix("//") ?: ""} ")
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> app.shell.scope.launch { dev.cliui.apps.Share.receive(app, i) }
            Intent.ACTION_MAIN -> if (i.hasCategory(Intent.CATEGORY_HOME) && Hub.cur != 0) Hub.focus(0)
        }
        input.setSelection(input.text.length)
    }

    private fun banner() {
        listOf(
            "┌─┐┬  ┬  ┬  ┌─┐┬ ┬┌┐┌┌─┐┬ ┬┌─┐┬─┐", "│  │  │  │  ├─┤│ │││││  ├─┤├┤ ├┬┘", "└─┘┴─┘┴  ┴─┘┴ ┴└─┘┘└┘└─┘┴ ┴└─┘┴└─",
        ).forEach { Hub.print(it, Tone.ACCENT) }
        Hub.print("cli-ui ${dev.cliui.BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · ${if (app.linux.installed()) "Debian 13 inside" else "type linux-install for Debian"}", Tone.OK)
        app.crashLog().takeIf { it.exists() && it.lastModified().toString() != app.store.get("state", "crash.seen") }?.let { f ->
            app.store.put("state", "crash.seen", f.lastModified().toString())
            Hub.print("cli-ui stopped unexpectedly at ${java.time.Instant.ofEpochMilli(f.lastModified()).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0)} — details: dmesg", Tone.WARN)
        }
        if (app.store.get("state", "setup_done") == null) input.post { run("setup") }
        else Setup.missing(app).takeIf { it > 0 }?.let { Hub.print("$it permission${if (it > 1) "s are" else " is"} off — setup", Tone.WARN) }
    }

    // ---------- running a line ----------
    private fun enter() {
        val text = input.text.toString(); input.setText(""); histPos = -1
        if (Hub.answer(text)) return
        if (text.isBlank()) { if (Hub.w().name == "call" && dev.cliui.phone.Calls.active().isEmpty()) Hub.close(Hub.cur); return }
        run(text)
    }

    fun run(raw: String) {
        var line = raw.trim()
        if (line == "!!") line = app.store.history().lastOrNull() ?: return
        app.store.addHistory(line)
        val w0 = Hub.w()
        // inside an app window its own sub-commands need no prefix: [sms]> ls -u
        val own = WINDOW_CMD[w0.name]?.let { app.registry.find(it) }
        val first = Lexer.lex(line).firstOrNull()?.text.orEmpty()
        if (line == "quit" && Hub.cur != 0) { Hub.print(Hub.prompt("", "", "") + line, Tone.INPUT); Hub.close(Hub.cur); return }
        if (own != null && (w0.name == "bluetoothctl" || (own is SubCommand && first in own.subs.keys) || first == "help")) line = "${own.name} " + (if (first == "help") "--help" else line)
        // a command for another app opens (or reuses) that app's window; the current one stays open
        val cmd = app.registry.find(first)
        val compound = Regex("""[|;&>]""").containsMatchIn(line.replace(Regex("\"[^\"]*\"|'[^']*'"), ""))
        app.shell.scope.launch {
            val ctx = WinCtx(Hub.w())
            withContext(ctx) {
                val target = cmd?.window
                if (target != null && !compound && Hub.w().name != target && !Hub.window(target)) return@withContext
                Hub.printWin(ctx.win, Hub.prompt(app.store.cfg("user"), app.store.cfg("host"), app.fs.cwd.replace(app.fs.home, "~")) + line, Tone.INPUT)
                ctx.win.running = coroutineContext[kotlinx.coroutines.Job]
                try { app.shell.run(line, sink = { t, tone -> Hub.printWin(ctx.win, t, tone) }) } catch (_: kotlinx.coroutines.CancellationException) { Hub.printWin(ctx.win, "^C", Tone.DIM) }
                finally { ctx.win.running = null; dev.cliui.notify.Alerts.mailcheck() }
            }
        }
    }

    // ---------- keys ----------
    /** Extra keys — look keys buttons (grey keys) · flat (coloured symbols) · off. */
    private fun buildKeys() {
        val r1 = listOf("ESC", "/", "-", "_", "↑", "~", "⏎"); val r2 = listOf("TAB", "CTRL", "ALT", "←", "↓", "→", "|")
        val style = Look.get("keys")
        listOf(R.id.keys1 to r1, R.id.keys2 to r2).forEach { (id, keys) ->
            val row = findViewById<LinearLayout>(id); row.removeAllViews(); row.visibility = if (style == "off") View.GONE else View.VISIBLE
            keys.forEach { k ->
                val v: TextView = if (style == "flat") TextView(this).apply {
                    text = FLAT[k] ?: k; gravity = android.view.Gravity.CENTER; setTextColor(Look.color("keys.color")); textSize = if (k.length == 1) 22f else 13f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); setPadding(0, 14, 0, 14); setBackgroundResource(android.R.drawable.list_selector_background)
                } else Button(this).apply { text = k; isAllCaps = false; typeface = Typeface.MONOSPACE; textSize = 12f; minHeight = 0; minimumHeight = 0; setPadding(0, 18, 0, 18) }
                v.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); v.setOnClickListener { key(k) }
                row.addView(v)
            }
        }
    }
    private val FLAT = mapOf("ESC" to "✕", "⏎" to "↵", "TAB" to "⇥", "CTRL" to "ctrl", "ALT" to "alt")

    private fun key(k: String) {
        when (k) {
            "CTRL" -> { ctrl = !ctrl; toast(if (ctrl) "CTRL: c stop · d end/exit · z pause · l clear · u clear line · r search · b tmux" else "") }
            "ALT" -> { alt = !alt; toast(if (alt) "ALT: 1–9 window · ←/→ previous/next" else "") }
            "TAB" -> tab()
            "ESC" -> if (Hub.w().ask != null) Hub.cancelAsk() else input.setText("")
            "⏎" -> enter()
            "↑" -> history(-1); "↓" -> history(+1)
            "←" -> if (alt) { alt = false; Hub.next(-1) } else input.setSelection((input.selectionStart - 1).coerceAtLeast(0))
            "→" -> if (alt) { alt = false; Hub.next(+1) } else input.setSelection((input.selectionStart + 1).coerceAtMost(input.length()))
            else -> if (alt && k.length == 1 && k[0].isDigit()) { alt = false; Hub.focus(k.toInt() - 1) } else input.text.insert(input.selectionStart, k)
        }
    }

    private fun hardKey(code: Int, ev: KeyEvent): Boolean {
        if (ev.isCtrlPressed && code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) { ctrlKey('a' + (code - KeyEvent.KEYCODE_A)); return true }
        return when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> { history(-1); true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { history(+1); true }
            KeyEvent.KEYCODE_TAB -> { tab(); true }
            KeyEvent.KEYCODE_ESCAPE -> { key("ESC"); true }
            else -> false
        }
    }

    private fun ctrlKey(c: Char) {
        ctrl = false
        when (c.lowercaseChar()) {
            'c' -> if (Hub.w().ask != null) Hub.cancelAsk() else Hub.w().running?.cancel()
            'd' -> if (Hub.w().ask?.choices?.contains(".") == true) { if (input.text.isNotBlank()) Hub.answer(input.text.toString()); input.setText(""); Hub.answer(".") } else if (input.text.isEmpty()) run("exit")
            'z' -> Hub.suspendCurrent()
            'l' -> Hub.clear(false)
            'u' -> input.setText("")
            'r' -> { val q = input.text.toString(); app.store.history().lastOrNull { q in it && it != q }?.let { input.setText(it); input.setSelection(it.length) } }
            'b' -> { tmux = true; toast("tmux: n next · p prev · w list · l last · c shell · x close · d home") }
        }
    }

    private fun tmuxKey(k: Char) {
        when (k) { 'n' -> Hub.next(1); 'p' -> Hub.next(-1); 'w' -> run("jobs"); 'l' -> Hub.find("")?.let { Hub.focus(it) }; 'c' -> run("linux"); 'x', '&' -> run("exit"); 'd' -> Hub.focus(0); else -> if (k.isDigit()) Hub.focus(k.digitToInt()) }
    }

    private fun history(d: Int) {
        val h = app.store.history(); if (h.isEmpty()) return
        histPos = if (histPos < 0) (if (d < 0) h.lastIndex else return) else (histPos + d)
        if (histPos >= h.size) { histPos = -1; input.setText(""); return }
        histPos = histPos.coerceAtLeast(0); input.setText(h[histPos]); input.setSelection(input.length())
    }

    private fun tab() {
        val v = input.text.toString(); if (v.isBlank()) return   // like bash: TAB on an empty line lists nothing
        val l = completion.complete(v); if (l.isEmpty()) return
        val words = Lexer.lex(v); val last = if (v.endsWith(" ") || words.isEmpty()) "" else words.last().text
        var cp = l[0]; l.forEach { s -> var i = 0; while (i < cp.length && i < s.length && cp[i].equals(s[i], true)) i++; cp = cp.take(i) }
        val base = v.dropLast(last.length)
        if (l.size == 1) input.setText(base + l[0] + if (l[0].endsWith("/")) "" else " ") else if (cp.length > last.length) input.setText(base + cp) else Hub.print(if (l.size > 24) "${l.size} matches — type more letters" else l.joinToString("   "), Tone.DIM)
        input.setSelection(input.length())
    }

    private fun suggest() {
        chips.removeAllViews()
        val mode = Look.get("chips")   // off (default) · answers · on — the user remembers the commands; chips are opt-in
        val ask = Hub.w().ask
        val list = when {
            mode == "off" -> emptyList()
            ask != null -> ask.choices.filter { it.startsWith(input.text.toString(), true) || ask.choices.contains(".") }
            mode == "on" && input.text.isNotBlank() -> completion.complete(input.text.toString()).take(12)
            else -> emptyList()
        }
        (chips.parent as View).visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        list.take(14).forEach { s -> chips.addView(Button(this).apply { text = s; isAllCaps = false; textSize = 11f; minHeight = 0; minimumHeight = 0; setOnClickListener { chip(s) } }) }
    }

    private fun chip(s: String) {
        val ask = Hub.w().ask
        if (ask != null && s in ask.choices) { if (input.text.isNotBlank() && ask.choices.contains(".")) Hub.answer(input.text.toString()); input.setText(""); Hub.answer(s); return }
        val v = input.text.toString(); val words = Lexer.lex(v); val last = if (v.endsWith(" ") || words.isEmpty()) "" else words.last().text
        input.setText(v.dropLast(last.length) + s + " "); input.setSelection(input.length())
    }

    // ---------- drawing ----------
    private fun refresh() {
        adapter.submit(Hub.w().lines.toList() + listOfNotNull(Hub.pendingLine())); lines.scrollToPosition((adapter.itemCount - 1).coerceAtLeast(0))
        prompt.text = Hub.prompt(app.store.cfg("user"), app.store.cfg("host"), app.fs.cwd.replace(app.fs.home, "~"))
        // Plain text with no suggestions. "Visible password" (an old trick to silence Gboard) makes keyboards such as
        // Brahmi show ***** — only `look keyboard strict` uses it. Real password type only while a PIN/password is asked.
        val type = android.text.InputType.TYPE_CLASS_TEXT or when {
            Hub.w().ask?.secret == true -> android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            Look.get("keyboard") == "strict" -> android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            else -> android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        if (input.inputType != type) input.inputType = type   // setting it restarts the keyboard, so only on change
        tabs.removeAllViews()
        Hub.wins.forEachIndexed { i, w -> tabs.addView(Button(this).apply { text = "${i + 1}:${w.name}${if (w.stopped) "⏸" else ""}"; isAllCaps = false; textSize = 11f; minHeight = 0; minimumHeight = 0
            alpha = if (i == Hub.cur) 1f else .6f; setOnClickListener { Hub.focus(i) } }) }
        suggest()
    }

    private fun toast(t: String) { if (t.isNotEmpty()) android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_SHORT).show() }

    private suspend fun biometric(reason: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        val p = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { d.complete(true) }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { d.complete(false) }
        })
        p.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(reason).setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build())
        return d.await()
    }

    inner class LinesAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var data: List<Line> = emptyList()
        fun submit(l: List<Line>) { data = l; notifyDataSetChanged() }
        override fun getItemCount() = data.size
        override fun onCreateViewHolder(p: ViewGroup, t: Int) = object : RecyclerView.ViewHolder(TextView(p.context).apply { typeface = Look.typeface; textSize = Look.size; setTextIsSelectable(true) }) {}
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) { (h.itemView as TextView).apply { text = data[i].text; setTextColor(Look.color(data[i].tone)); typeface = Look.typeface; textSize = Look.size } }
    }

    companion object {
        /** window name → command whose sub-commands work without the prefix inside that window */
        val WINDOW_CMD = mapOf("sms" to "sms", "mail" to "mail", "call" to "call", "pkg" to "pkg", "contacts" to "contacts", "bluetoothctl" to "bluetoothctl", "wa" to "wa")
    }
}
