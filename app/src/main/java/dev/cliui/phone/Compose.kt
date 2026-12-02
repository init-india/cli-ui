package dev.cliui.phone

import dev.cliui.core.Ctx

/**
 * Writing, the way mail(1) does it: type lines, end with a line holding only "." (or CTRL+D),
 * then `Send? [Y/n/d]` — Enter sends. Typing send / draft / cancel on a line also works.
 */
object Compose {
    enum class Act { SEND, DRAFT, CANCEL }
    data class Result(val body: String, val act: Act)

    suspend fun write(c: Ctx, attach: (suspend () -> Unit)? = null): Result {
        c.out("│ write your message · end with a line holding only  .  (or CTRL+D)", dev.cliui.core.Tone.WARN)
        val lines = mutableListOf<String>()
        while (true) {
            val l = c.ask("│ > ", listOf(".", "send", "draft", "cancel"))
            when (l.trim().lowercase()) {
                "send" -> return Result(lines.joinToString("\n").trim(), Act.SEND)
                "draft" -> return Result(lines.joinToString("\n").trim(), Act.DRAFT)
                "cancel" -> return Result("", Act.CANCEL)
                "." -> {
                    val body = lines.joinToString("\n").trim()
                    if (body.isEmpty()) return Result("", Act.CANCEL)
                    while (true) {
                        val v = c.ask("│ Send? [Y/n/d${if (attach != null) "/a" else ""}] ", listOfNotNull("y", "n", "d", if (attach != null) "a" else null)).trim().lowercase()
                        when (v) { "", "y", "yes" -> return Result(body, Act.SEND); "n", "no" -> return Result(body, Act.CANCEL); "d" -> return Result(body, Act.DRAFT); "a" -> attach?.invoke() }
                    }
                }
                else -> lines += l
            }
        }
    }
}
