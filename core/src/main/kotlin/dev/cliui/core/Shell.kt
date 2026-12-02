package dev.cliui.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/** What the shell needs from the screen. Implemented by the Android terminal (and by tests). */
interface Terminal {
    fun print(text: String, tone: Tone)
    suspend fun ask(question: String, choices: List<String>, secret: Boolean): String
    suspend fun authenticate(scope: String, reason: String): Boolean
    suspend fun window(name: String): Boolean
}

/** Files for redirects (> >> <) and `source`. The app maps paths into the Linux home. */
interface Fs {
    fun read(path: String): String?
    fun write(path: String, text: String, append: Boolean): Boolean
    fun list(dir: String): List<String>
    fun isDir(path: String): Boolean
    val home: String
    var cwd: String
}

/** A background shell job (`cmd &`). */
class Job(val id: Int, val cmd: String) {
    @Volatile var cancelled = false
    internal var handle: kotlinx.coroutines.Job? = null
    fun cancel() { cancelled = true; handle?.cancel() }
}

/**
 * A small POSIX-style shell: aliases, variables ($X ${X} $? ~), pipelines, redirects, and-or lists,
 * `;` and background `&` jobs. Every command returns an exit status, so `&&` / `||` work with phone commands too.
 */
class Shell(
    val registry: Registry,
    val term: Terminal,
    val fs: Fs,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    val env = linkedMapOf("HOME" to fs.home, "USER" to "user", "SHELL" to "/bin/bash", "EDITOR" to "nano", "PAGER" to "less", "PATH" to "/usr/local/bin:/usr/bin:/bin")
    val aliases = linkedMapOf<String, String>()
    var last = 0; private set
    val jobs = mutableListOf<Job>()
    private val jobIds = AtomicInteger(0)
    /** Called when a command is not found (Debian command-not-found, app names …). Return null to fall through. */
    var notFound: (suspend (List<String>, Ctx) -> Int?)? = null

    // ---------- parsing ----------
    private data class Stage(val argv: List<Tok>, val outFile: String?, val append: Boolean, val inFile: String?, val errNull: Boolean)
    private data class Part(val stages: List<Stage>, val joinOp: String?)       // joinOp: && or || before this part
    private data class Group(val parts: List<Part>, val background: Boolean, val text: String)

    private fun parse(toks: List<Tok>, src: String): List<Group> {
        val groups = mutableListOf<Group>()
        var parts = mutableListOf<Part>()
        var stages = mutableListOf<Stage>()
        var argv = mutableListOf<Tok>()
        var outF: String? = null; var app = false; var inF: String? = null; var errNull = false
        var join: String? = null
        var i = 0
        fun endStage() { if (argv.isNotEmpty()) stages += Stage(argv, outF, app, inF, errNull); argv = mutableListOf(); outF = null; app = false; inF = null; errNull = false }
        fun endPart(next: String?) { endStage(); if (stages.isNotEmpty()) parts += Part(stages, join); stages = mutableListOf(); join = next }
        fun endGroup(bg: Boolean) { endPart(null); if (parts.isNotEmpty()) groups += Group(parts, bg, src); parts = mutableListOf() }
        while (i < toks.size) {
            val t = toks[i]
            when (t.op) {
                null -> argv += t
                "|" -> endStage()
                ">", ">>" -> { outF = toks.getOrNull(i + 1)?.text; app = t.op == ">>"; i++ }
                "<" -> { inF = toks.getOrNull(i + 1)?.text; i++ }
                "2>" -> { errNull = toks.getOrNull(i + 1)?.text == "/dev/null"; i++ }
                "&&", "||" -> endPart(t.op)
                ";" -> endGroup(false)
                "&" -> endGroup(true)
            }
            i++
        }
        endGroup(false)
        return groups
    }

    // ---------- expansion ----------
    fun expand(word: Tok): String {
        var s = word.text
        if (!word.quoted && (s == "~" || s.startsWith("~/"))) s = fs.home + s.substring(1)
        val re = Regex("""\$(\?|\{\w+\}|\w+)""")
        s = re.replace(s) { m ->
            val k = m.groupValues[1].trim('{', '}')
            if (k == "?") last.toString() else env[k] ?: ""
        }
        return s.replace('\u0000', '$')
    }

    // ---------- running ----------
    /** Run one input line. Returns the exit status of the last foreground list. */
    suspend fun run(line: String, depth: Int = 0, job: Job? = null, sink: ((String, Tone) -> Unit)? = null): Int {
        if (depth > 12) { term.print("bash: too much recursion", Tone.ERROR); return 1 }
        val groups = parse(Lexer.lex(line), line)
        var st = 0
        for (g in groups) {
            if (g.background) { startJob(g, depth); st = 0; continue }
            st = runGroup(g, depth, job, sink)
        }
        last = st
        return st
    }

    private fun startJob(g: Group, depth: Int) {
        val text = g.parts.joinToString(" ") { p -> (p.joinOp?.let { "$it " } ?: "") + p.stages.joinToString(" | ") { s -> s.argv.joinToString(" ") { it.text } } }
        val job = Job(jobIds.incrementAndGet(), text)
        jobs += job
        term.print("[${job.id}] ${4000 + job.id}", Tone.DIM)
        job.handle = scope.launch {
            val r = runCatching { runGroup(g, depth, job, null) }.getOrDefault(1)
            jobs.remove(job)
            if (!job.cancelled) term.print("[${job.id}]+  ${if (r == 0) "Done" else "Exit $r"}                    ${job.cmd}", if (r == 0) Tone.OK else Tone.WARN)
        }
    }

    private suspend fun runGroup(g: Group, depth: Int, job: Job?, sink: ((String, Tone) -> Unit)?): Int {
        var st = 0
        for (p in g.parts) {
            if (job?.cancelled == true) return 143
            if (p.joinOp == "&&" && st != 0) continue
            if (p.joinOp == "||" && st == 0) continue
            st = runPipeline(p.stages, depth, job, sink)
            last = st
        }
        return st
    }

    private suspend fun runPipeline(stages: List<Stage>, depth: Int, job: Job?, sink: ((String, Tone) -> Unit)?): Int {
        var input: List<String> = emptyList()
        var st = 0
        for ((k, s) in stages.withIndex()) {
            val argv = s.argv.map { expand(it) }
            if (s.inFile != null) input = fs.read(s.inFile)?.removeSuffix("\n")?.lines() ?: run { term.print("bash: ${s.inFile}: No such file or directory", Tone.ERROR); return 1 }
            val lastStage = k == stages.lastIndex
            val captured = mutableListOf<String>()
            val capture = !lastStage || s.outFile != null
            val ctx = StageCtx(input, capture, captured, job, sink, s.errNull)
            st = dispatch(argv, ctx, depth)
            if (s.outFile != null) {
                if (s.outFile != "/dev/null" && !fs.write(s.outFile, if (captured.isEmpty()) "" else captured.joinToString("\n") + "\n", s.append)) {
                    term.print("bash: ${s.outFile}: Permission denied", Tone.ERROR); return 1
                }
                input = emptyList()
            } else input = captured
        }
        return st
    }

    suspend fun dispatch(argv: List<String>, ctx: Ctx, depth: Int): Int {
        if (argv.isEmpty()) return 0
        val name = argv[0]; val args = argv.drop(1)
        aliases[name]?.let { a -> if (depth < 6) return run(a + " " + args.joinToString(" ") { Lexer.quote(it) }, depth + 1, ctx.job) }
        if (Regex("""^[A-Za-z_]\w*=.*""").matches(name) && args.isEmpty()) { env[name.substringBefore('=')] = name.substringAfter('='); return 0 }
        val cmd = registry.find(name)
        if (cmd != null) {
            if (args.size == 1 && args[0] in setOf("--help", "-h") && cmd !is SubCommand) { cmd.help.lines().forEach { ctx.out(it, Tone.OK) }; return 0 }
            return try { cmd.run(args, ctx) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { ctx.err("$name: ${e.message ?: e.javaClass.simpleName}"); 1 }
        }
        notFound?.invoke(argv, ctx)?.let { return it }
        ctx.err("bash: $name: command not found")
        return 127
    }

    /** Context for one pipeline stage. */
    private inner class StageCtx(
        override val stdin: List<String>,
        override val piped: Boolean,
        private val captured: MutableList<String>,
        override val job: Job?,
        private val sink: ((String, Tone) -> Unit)?,
        private val errNull: Boolean,
    ) : Ctx {
        override val env: MutableMap<String, String> get() = this@Shell.env
        override fun out(text: String, tone: Tone) {
            if (job?.cancelled == true) return
            if (tone == Tone.ERROR) { if (!errNull) (sink ?: term::print).invoke(text, tone); return }
            if (piped) captured += text.lines() else (sink ?: term::print).invoke(text, tone)
        }
        override suspend fun ask(question: String, choices: List<String>, secret: Boolean) = term.ask(question, choices, secret)
        override suspend fun authenticate(scope: String, reason: String) = term.authenticate(scope, reason)
        override suspend fun exec(line: String) = run(line, 1, job, sink)
        override suspend fun window(name: String) = if (piped || job != null) true else term.window(name)
    }

    /** `source file`: run each line; used for ~/.bashrc at start. */
    suspend fun source(path: String, quiet: Boolean = true): Int {
        val text = fs.read(path) ?: return 1
        val sink: (String, Tone) -> Unit = { t, tone -> if (!quiet || tone == Tone.ERROR) term.print(t, tone) }
        var st = 0
        for (l in text.lines()) { if (l.isNotBlank() && !l.trimStart().startsWith("#")) st = run(l, 1, null, sink) }
        return st
    }
}
