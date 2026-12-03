package dev.cliui.phone

import android.provider.CallLog.Calls as CL
import dev.cliui.App
import dev.cliui.core.Args
import dev.cliui.core.Ctx
import dev.cliui.core.Tone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Call history from the system call log (READ_CALL_LOG; we are the default Phone app). */
object CallLog {
    data class Row(val time: Long, val type: String, val name: String, val number: String, val seconds: Long)
    private val fmt = SimpleDateFormat("ddMMyy HH:mm", Locale.US)
    fun fmt(t: Long): String = fmt.format(Date(t))

    fun rows(limit: Int = 500): List<Row> = runCatching {
        App.instance.contentResolver.query(CL.CONTENT_URI, arrayOf(CL.DATE, CL.TYPE, CL.CACHED_NAME, CL.NUMBER, CL.DURATION), null, null, "${CL.DATE} DESC")?.use { c ->
            buildList { while (c.moveToNext() && size < limit) add(Row(c.getLong(0), when (c.getInt(1)) { CL.INCOMING_TYPE -> "in"; CL.OUTGOING_TYPE -> "out"; CL.MISSED_TYPE -> "missed"; CL.REJECTED_TYPE -> "rejected"; CL.BLOCKED_TYPE -> "blocked"; else -> "other" }, c.getString(2) ?: c.getString(3) ?: "?", c.getString(3) ?: "", c.getLong(4))) }
        }
    }.getOrNull().orEmpty()

    private fun day(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()
    private fun dayLabel(d: LocalDate): String = LocalDate.now().let { now -> when (d) { now -> "Today"; now.minusDays(1) -> "Yesterday"; else -> d.format(DateTimeFormatter.ofPattern(if (d.year == now.year) "EEE d MMM" else "EEE d MMM yyyy", Locale.US)) } }
    private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private fun mark(type: String) = when (type) { "in" -> "↙ in      "; "out" -> "↗ out     "; "missed" -> "✗ missed  "; "rejected" -> "✗ rejected"; "blocked" -> "⊘ blocked "; else -> "· other   " }
    private fun dur(s: Long) = if (s <= 0) "" else if (s < 3600) "%d:%02d".format(s / 60, s % 60) else "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)

    /**
     * calls [-m|--missed] [-i|--in] [-o|--out] [today|yesterday|week] [name|number] [-n N] [-v]
     * Grouped by day, newest at the bottom (next to the prompt). Piped output is one plain line per call for grep/awk.
     */
    fun history(a: List<String>, c: Ctx): Int {
        val o = Args(a); var l = rows(2000)
        if (o.has("m", "missed")) l = l.filter { it.type == "missed" || it.type == "rejected" }
        if (o.has("i", "in")) l = l.filter { it.type == "in" }
        if (o.has("o", "out")) l = l.filter { it.type == "out" }
        val words = o.positional.toMutableList(); val today = LocalDate.now()
        listOf("o", "v").forEach { f -> o.str(f)?.let { words.add(0, it) } }   // -o / -v take no value here
        when (words.firstOrNull()?.lowercase()) {
            "today" -> { words.removeAt(0); l = l.filter { day(it.time) == today } }
            "yesterday" -> { words.removeAt(0); l = l.filter { day(it.time) == today.minusDays(1) } }
            "week" -> { words.removeAt(0); l = l.filter { !day(it.time).isBefore(today.minusDays(6)) } }
        }
        words.joinToString(" ").takeIf { it.isNotBlank() }?.let { q -> val digits = q.filter { it.isDigit() }.takeLast(9)
            l = l.filter { it.name.contains(q, true) || (digits.length >= 3 && it.number.filter { ch -> ch.isDigit() }.contains(digits)) } }
        val shown = l.take(o.int(if (c.piped) Int.MAX_VALUE else 50, "n")).reversed()
        if (shown.isEmpty()) { c.out(if (o.has("m", "missed")) "no missed calls" else "no calls"); return 1 }
        if (c.piped) { shown.forEach { r -> c.out("${day(r.time)} ${Instant.ofEpochMilli(r.time).atZone(ZoneId.systemDefault()).format(HM)}\t${r.type}\t${r.name}\t${r.number}\t${r.seconds}") }; return 0 }
        var last: LocalDate? = null
        shown.forEach { r ->
            val d = day(r.time); if (d != last) { c.out(dayLabel(d), Tone.ACCENT); last = d }
            val who = if (o.has("v") && r.name != r.number) "${r.name} ${r.number}" else r.name
            c.out("  ${Instant.ofEpochMilli(r.time).atZone(ZoneId.systemDefault()).format(HM)}  ${mark(r.type)} ${who.take(22).padEnd(22)} ${dur(r.seconds)}".trimEnd(),
                if (r.type == "missed" || r.type == "rejected") Tone.WARN else Tone.NORMAL)
        }
        val missedToday = rows(300).count { it.type == "missed" && day(it.time) == today }
        c.dim("${shown.size} call${if (shown.size == 1) "" else "s"}${if (missedToday > 0) " · $missedToday missed today" else ""} · call <name> to call back · calls -m missed · calls <name> · calls -v numbers")
        return 0
    }

    /** "today 2 calls (1 missed) · last 7 days 5" — shown when a call rings or ends. */
    fun summaryFor(number: String): String {
        val tail = number.filter { it.isDigit() }.takeLast(9); val now = System.currentTimeMillis()
        val l = rows(300).filter { it.number.filter { ch -> ch.isDigit() }.endsWith(tail) }
        val today = l.filter { now - it.time < 86_400_000 }; val week = l.filter { now - it.time < 7 * 86_400_000 }
        return "today ${today.size} call${if (today.size == 1) "" else "s"}${today.count { it.type == "missed" }.let { if (it > 0) " ($it missed)" else "" }} · last 7 days ${week.size}"
    }
}
