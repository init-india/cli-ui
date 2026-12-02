package dev.cliui.core

/** Where an installable thing comes from. */
enum class Source(val label: String) { BUILTIN("built-in"), DEBIAN("debian"), FDROID("f-droid"), PLAY("play") }

/**
 * One installable entry. [cli] = a command-line program (Debian package or built-in);
 * [cliMode] = an Android app the launcher can drive in CLI mode (WhatsApp, Gmail …).
 */
data class Pkg(
    val id: String, val name: String, val source: Source, val cli: Boolean, val summary: String,
    val version: String = "", val sizeMb: Int = 0, val tags: String = "", val cliMode: Boolean = false,
    val packageName: String? = null, val installed: Boolean = false,
)

/**
 * The preference rule used by `pkg search` / `pkg install`:
 * built-in → Debian CLI tool → app with a CLI mode → F-Droid app → Play app.
 */
object Prefer {
    fun rank(p: Pkg) = when {
        p.source == Source.BUILTIN -> 0
        p.cli -> 1
        p.cliMode -> 2
        p.source == Source.FDROID -> 3
        else -> 4
    }

    fun matches(p: Pkg, q: String): Boolean { val s = "${p.id} ${p.name} ${p.summary} ${p.tags}".lowercase(); return q.lowercase().split(' ').filter { it.isNotBlank() }.all { it in s } }

    fun search(all: List<Pkg>, q: String, allowed: Set<Source> = Source.values().toSet()) =
        all.filter { it.source in allowed && matches(it, q) }.sortedWith(compareBy({ rank(it) }, { it.name.lowercase() }))

    /** What `pkg install <q>` picks, plus a CLI alternative to offer when the user named a GUI app. */
    data class Choice(val pick: Pkg, val offerInstead: Pkg?)

    fun choose(all: List<Pkg>, q: String, gui: Boolean = false, allowed: Set<Source> = Source.values().toSet()): Choice? {
        val l = search(all, q, allowed); if (l.isEmpty()) return null
        val exact = l.firstOrNull { it.id.equals(q, true) || it.name.equals(q, true) || it.packageName == q }
        val pick = exact ?: if (gui) (l.firstOrNull { !it.cli } ?: l[0]) else l[0]
        val alt = if (exact != null && !exact.cli && !gui) l.firstOrNull { it.cli && it != exact } else null
        return Choice(pick, alt)
    }
}
