package dev.cliui.core

/** Tab completion: command names, then each command's own sub-commands/flags/args, then paths. */
/** [extra]: more first words — installed apps and Debian programs, supplied by the app. */
class Completion(private val registry: Registry, private val shell: Shell, private val extra: () -> Collection<String> = { emptyList() }) {
    fun complete(line: String): List<String> {
        val words = Lexer.lex(line).filter { it.op == null }.map { it.text }.toMutableList()
        if (line.endsWith(" ") || words.isEmpty()) words += ""
        val part = words.last()
        if (words.size == 1) return (registry.names() + shell.aliases.keys + extra()).filter { it.startsWith(part, ignoreCase = true) && !it.startsWith("__") && it != "." }.distinct().sorted()
        val cmd = registry.find(words[0])
        val own = cmd?.complete(words.drop(1)).orEmpty().filter { it.startsWith(part, ignoreCase = true) }
        if (own.isNotEmpty()) return own
        return paths(part)
    }

    private fun paths(part: String): List<String> {
        val fs = shell.fs
        val dirPart = part.substringBeforeLast('/', "")
        val dir = when {
            part.startsWith("/") -> dirPart.ifEmpty { "/" }
            part.startsWith("~") -> fs.home + dirPart.removePrefix("~")
            dirPart.isEmpty() -> fs.cwd
            else -> fs.cwd + "/" + dirPart
        }
        val prefix = if ('/' in part) part.substringBeforeLast('/') + "/" else ""
        val leaf = part.substringAfterLast('/')
        return fs.list(dir).filter { it.startsWith(leaf) }.map { prefix + it + if (fs.isDir("$dir/$it")) "/" else "" }.sorted()
    }
}

/** man(1) page made from a command's summary and help text. */
object Man {
    fun page(c: Command, section: String = "cli-ui"): List<String> {
        val h = c.help.lines()
        val synopsis = h.filter { it.startsWith("Usage:") || it.trimStart().startsWith(c.name) }.take(4).map { it.removePrefix("Usage:").trim() }
        return buildList {
            add("${c.name.uppercase()}(1)${" ".repeat(maxOf(2, 30 - c.name.length))}$section")
            add(""); add("NAME"); add("       ${c.name} - ${c.summary}")
            if (c.aliases.isNotEmpty()) add("       also: ${c.aliases.joinToString(", ")}")
            add(""); add("SYNOPSIS"); (synopsis.ifEmpty { listOf("${c.name} [options]") }).forEach { add("       $it") }
            add(""); add("DESCRIPTION"); h.filterNot { it.startsWith("Usage:") }.forEach { add("       ${it.trimEnd()}") }
            add(""); add("SEE ALSO"); add("       ${c.name} --help, help, apropos")
        }
    }
}
