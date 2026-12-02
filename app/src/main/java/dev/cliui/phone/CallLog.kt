package dev.cliui.phone

import android.provider.CallLog.Calls as CL
import dev.cliui.App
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

    /** "today 2 calls (1 missed) · last 7 days 5" — shown when a call rings or ends. */
    fun summaryFor(number: String): String {
        val tail = number.filter { it.isDigit() }.takeLast(9); val now = System.currentTimeMillis()
        val l = rows(300).filter { it.number.filter { ch -> ch.isDigit() }.endsWith(tail) }
        val today = l.filter { now - it.time < 86_400_000 }; val week = l.filter { now - it.time < 7 * 86_400_000 }
        return "today ${today.size} call${if (today.size == 1) "" else "s"}${today.count { it.type == "missed" }.let { if (it > 0) " ($it missed)" else "" }} · last 7 days ${week.size}"
    }
}
