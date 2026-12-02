package dev.cliui.core

/** One shell token. [op] is set for operators: ; & && || | > >> < 2> ; null for words. */
data class Tok(val text: String, val op: String? = null, val quoted: Boolean = false)

/**
 * Bash-like lexer: '...' literal, "..." with \ escapes and $VAR expansion left to the shell,
 * \x escapes, # comments, and the operators ; & && || | > >> < 2>.
 */
object Lexer {
    fun lex(line: String): List<Tok> {
        val out = mutableListOf<Tok>()
        val cur = StringBuilder()
        var inWord = false
        var quoted = false
        var i = 0
        fun flush() {
            if (inWord) { out += Tok(cur.toString(), null, quoted); cur.clear(); inWord = false; quoted = false }
        }
        fun op(s: String) { flush(); out += Tok(s, s) }
        while (i < line.length) {
            val c = line[i]
            val n = line.getOrNull(i + 1)
            when {
                c == '\'' -> {
                    inWord = true; quoted = true
                    val end = line.indexOf('\'', i + 1).let { if (it < 0) line.length else it }
                    // single quotes: protect $ from expansion by marking with \u0000
                    cur.append(line.substring(i + 1, end).replace("$", "\u0000"))
                    i = end
                }
                c == '"' -> {
                    inWord = true; quoted = true; i++
                    while (i < line.length && line[i] != '"') {
                        if (line[i] == '\\' && i + 1 < line.length && line[i + 1] in "\"\\$`") i++
                        cur.append(line[i]); i++
                    }
                }
                c == '\\' && n != null -> { inWord = true; cur.append(if (n == '$') '\u0000' else n); i++ }
                c == '#' && !inWord -> break
                c.isWhitespace() -> flush()
                c == ';' -> op(";")
                c == '&' && n == '&' -> { op("&&"); i++ }
                c == '|' && n == '|' -> { op("||"); i++ }
                c == '|' -> op("|")
                c == '&' && n != '>' -> op("&")
                c == '2' && n == '>' && !inWord -> { op("2>"); i++ }
                c == '>' && n == '>' -> { op(">>"); i++ }
                c == '>' -> op(">")
                c == '<' -> op("<")
                else -> { inWord = true; cur.append(c) }
            }
            i++
        }
        flush()
        return out
    }

    fun quote(s: String): String =
        if (s.isNotEmpty() && s.all { it.isLetterOrDigit() || it in "-_./:@+=,%~" }) s
        else "'" + s.replace("'", "'\\''") + "'"
}
