package dev.cliui.core

class Registry {
    private val byName = linkedMapOf<String, Command>()
    private val primary = mutableListOf<Command>()

    fun add(vararg cmds: Command) = cmds.forEach { c ->
        primary.removeAll { it.name == c.name }
        primary += c
        byName[c.name] = c
        c.aliases.forEach { byName[it] = c }
    }

    fun find(name: String): Command? = byName[name]
    fun all(): List<Command> = primary.sortedBy { it.name }
    fun names(): Set<String> = byName.keys
}
