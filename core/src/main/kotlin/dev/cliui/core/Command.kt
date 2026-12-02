package dev.cliui.core

/** Colour roles; the UI maps them to the active `look`. */
enum class Tone { NORMAL, DIM, ACCENT, OK, WARN, ERROR, INPUT }

/**
 * Everything a command can use. One instance per pipeline stage.
 * Output written with [out] goes to the next stage of a pipe, to a redirect, or to the window.
 */
interface Ctx {
    val stdin: List<String>
    /** True when output goes into a pipe or file (commands should print plain lines then). */
    val piped: Boolean
    val env: MutableMap<String, String>
    val job: Job?

    fun out(text: String, tone: Tone = Tone.NORMAL)
    fun err(text: String) = out(text, Tone.ERROR)
    fun ok(text: String) = out(text, Tone.OK)
    fun dim(text: String) = out(text, Tone.DIM)

    /** Ask on the prompt line. [choices] become tap chips. [secret] masks input. */
    suspend fun ask(question: String, choices: List<String> = emptyList(), secret: Boolean = false): String
    /** `[y/N]` question; default no. */
    suspend fun confirm(question: String): Boolean = ask("$question [y/N] ", listOf("y", "n")).trim().lowercase() in setOf("y", "yes")
    /** Fingerprint / PIN, at most once per session per [scope] ("sms", "mail", "delete" …). */
    suspend fun authenticate(scope: String, reason: String): Boolean
    /** Run another command line (aliases, functions, cron, the Debian bridge). Returns exit status. */
    suspend fun exec(line: String): Int
    /** Open (or switch to) the window for an app; returns false if the user refused authentication. */
    suspend fun window(name: String): Boolean
}

/** A command. Return the exit status: 0 = success. */
interface Command {
    val name: String
    val aliases: List<String> get() = emptyList()
    /** First line of `--help` and of the man page NAME section. */
    val summary: String
    /** Full text for `cmd --help` and `man cmd` (SYNOPSIS + DESCRIPTION). */
    val help: String get() = summary
    /** Window the command opens when typed from another window (null = runs in place). */
    val window: String? get() = null
    /** Sub-commands, flags and argument suggestions for Tab. */
    fun complete(args: List<String>): List<String> = emptyList()
    suspend fun run(args: List<String>, ctx: Ctx): Int
}

/** Flag parser: --name=value, --flag, -n 5, -u; the rest are positional. */
class Args(raw: List<String>) {
    val positional = mutableListOf<String>()
    private val flags = mutableMapOf<String, String?>()

    init {
        var i = 0
        while (i < raw.size) {
            val a = raw[i]
            when {
                a == "--" -> { positional += raw.drop(i + 1); break }
                a.startsWith("--") && a.length > 2 -> {
                    val eq = a.indexOf('=')
                    if (eq > 0) flags[a.substring(2, eq)] = a.substring(eq + 1) else flags[a.substring(2)] = null
                }
                a.startsWith("-") && a.length == 2 && !a[1].isDigit() -> {
                    val next = raw.getOrNull(i + 1)
                    if (next != null && !next.startsWith("-") && a[1] in VALUE_FLAGS) { flags[a.substring(1)] = next; i++ }
                    else flags[a.substring(1)] = null
                }
                else -> positional += a
            }
            i++
        }
    }

    fun has(vararg names: String) = names.any { flags.containsKey(it) }
    fun str(vararg names: String): String? = names.firstNotNullOfOrNull { flags[it] }
    fun int(default: Int, vararg names: String): Int = str(*names)?.toIntOrNull() ?: default

    companion object { const val VALUE_FLAGS = "nspdvtfo" }
}

/** Helper for `tool sub …` commands (sms ls, pkg install, nmcli radio …). */
abstract class SubCommand : Command {
    abstract val subs: Map<String, suspend (List<String>, Ctx) -> Int>
    open val defaultSub: String? = null

    override suspend fun run(args: List<String>, ctx: Ctx): Int {
        if (args.firstOrNull() in setOf("--help", "-h", "help")) { help.lines().forEach { ctx.out(it, Tone.OK) }; return 0 }
        val sub = args.firstOrNull() ?: defaultSub ?: run { help.lines().forEach { ctx.out(it, Tone.OK) }; return 0 }
        val fn = subs[sub] ?: return fallback(args, ctx)
        return fn(if (args.isEmpty()) emptyList() else args.drop(1), ctx)
    }

    /** Called when the first argument is not a sub-command (e.g. `sms amit`). */
    open suspend fun fallback(args: List<String>, ctx: Ctx): Int {
        ctx.err("$name: unknown command '${args.first()}' — $name --help"); return 2
    }

    override fun complete(args: List<String>): List<String> =
        if (args.size <= 1) (subs.keys + "--help").filter { it.startsWith(args.firstOrNull() ?: "") } else emptyList()
}

/** A command made from a lambda — for the many small tools. */
class Simple(
    override val name: String,
    override val summary: String,
    override val help: String = summary,
    override val aliases: List<String> = emptyList(),
    override val window: String? = null,
    private val comp: (List<String>) -> List<String> = { emptyList() },
    private val body: suspend (List<String>, Ctx) -> Int,
) : Command {
    override fun complete(args: List<String>) = comp(args)
    override suspend fun run(args: List<String>, ctx: Ctx) = body(args, ctx)
}
