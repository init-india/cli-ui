package dev.cliui.core

import java.time.LocalDateTime

/** crontab(5) matching: m h dom mon dow command, with * , - / and @hourly @daily @weekly @monthly @reboot. */
object Cron {
    private val NICK = mapOf("@hourly" to "0 * * * *", "@daily" to "0 0 * * *", "@midnight" to "0 0 * * *", "@weekly" to "0 0 * * 0", "@monthly" to "0 0 1 * *", "@yearly" to "0 0 1 1 *", "@annually" to "0 0 1 1 *")

    data class Entry(val fields: List<String>?, val command: String, val atReboot: Boolean)

    fun parse(line: String): Entry? {
        val l = line.trim(); if (l.isEmpty() || l.startsWith("#")) return null
        val first = l.substringBefore(' ')
        if (first == "@reboot") return Entry(null, l.substringAfter(' ').trim(), true)
        val spec = NICK[first]?.let { "$it ${l.substringAfter(' ').trim()}" } ?: l
        val f = spec.split(Regex("\\s+"), limit = 6)
        if (f.size < 6) return null
        return Entry(f.take(5), f[5], false)
    }

    fun field(f: String, v: Int, lo: Int, hi: Int): Boolean = f == "*" || f.split(',').any { part ->
        val (range, stepS) = part.split('/').let { it[0] to it.getOrNull(1) }
        val step = stepS?.toIntOrNull() ?: 1
        val (a, b) = when {
            range == "*" -> lo to hi
            '-' in range -> range.substringBefore('-').toInt() to range.substringAfter('-').toInt()
            else -> range.toInt().let { it to if (stepS != null) hi else it }
        }
        v in a..b && (v - a) % step == 0
    }

    fun due(e: Entry, t: LocalDateTime): Boolean {
        val f = e.fields ?: return false
        val dow = t.dayOfWeek.value % 7 // Sunday = 0
        return field(f[0], t.minute, 0, 59) && field(f[1], t.hour, 0, 23) && field(f[2], t.dayOfMonth, 1, 31) &&
            field(f[3], t.monthValue, 1, 12) && (field(f[4], dow, 0, 7) || (dow == 0 && field(f[4], 7, 0, 7)))
    }

    fun dueCommands(crontab: String, t: LocalDateTime) = crontab.lines().mapNotNull { parse(it) }.filter { due(it, t) }.map { it.command }
    fun rebootCommands(crontab: String) = crontab.lines().mapNotNull { parse(it) }.filter { it.atReboot }.map { it.command }
}

/** at(1) time parsing: HH:MM, now + N min|hours|days. Returns epoch millis or null. */
object AtTime {
    fun parse(words: List<String>, now: LocalDateTime): Pair<LocalDateTime, Int>? {
        if (words.firstOrNull() == "now" && words.getOrNull(1) == "+") {
            val n = words.getOrNull(2)?.toLongOrNull() ?: return null
            val u = words.getOrNull(3)?.lowercase() ?: "min"
            val t = when {
                u.startsWith("h") -> now.plusHours(n)
                u.startsWith("d") -> now.plusDays(n)
                else -> now.plusMinutes(n)
            }
            return t to 4
        }
        val m = Regex("""^(\d{1,2}):?(\d{2})$""").find(words.firstOrNull() ?: return null) ?: return null
        var t = now.withHour(m.groupValues[1].toInt()).withMinute(m.groupValues[2].toInt()).withSecond(0).withNano(0)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t to 1
    }
}
