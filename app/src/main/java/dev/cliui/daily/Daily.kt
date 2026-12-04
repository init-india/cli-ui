package dev.cliui.daily

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.AlarmClock
import android.provider.CalendarContract
import dev.cliui.App
import dev.cliui.core.Args
import dev.cliui.core.Calc
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.Tone
import dev.cliui.nav.Geo
import dev.cliui.nav.Navigator
import dev.cliui.sys.Perms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Everyday phone jobs without opening an app: alarm, timer, remind, cal, todo, calc, playerctl, weather. */
object Daily {
    private val zone get() = ZoneId.systemDefault()

    // ---------- time words ----------
    /** 6 · 6:30 · 06:30 · 6am · 6:30pm · 18:00 */
    fun clock(s: String): LocalTime? {
        val m = Regex("""^(\d{1,2})(?::(\d{2}))?\s*(am|pm)?$""").find(s.lowercase().trim()) ?: return null
        var h = m.groupValues[1].toInt(); val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        when (m.groupValues[3]) { "pm" -> if (h < 12) h += 12; "am" -> if (h == 12) h = 0 }
        return if (h in 0..23 && min in 0..59) LocalTime.of(h, min) else null
    }
    /** 10m · 1h30m · 90s · 2h · 45 (minutes) */
    fun duration(s: String): Long? {
        if (s.all { it.isDigit() }) return s.toLongOrNull()?.times(60)
        val parts = Regex("""(\d+)\s*([hms])""").findAll(s.lowercase()).toList()
        if (parts.isEmpty() || parts.sumOf { it.value.length } != s.lowercase().replace(" ", "").length) return null
        return parts.sumOf { p -> p.groupValues[1].toLong() * when (p.groupValues[2]) { "h" -> 3600L; "m" -> 60L; else -> 1L } }
    }
    /** today · tomorrow · mon…sun · 25/12 · 2026-12-25 */
    fun date(s: String): LocalDate? {
        val t = LocalDate.now(); val w = s.lowercase()
        return when {
            w == "today" -> t; w == "tomorrow" || w == "tmrw" -> t.plusDays(1)
            w.length >= 3 && DayOfWeek.values().any { it.name.lowercase().startsWith(w) } ->
                DayOfWeek.values().first { it.name.lowercase().startsWith(w) }.let { d -> var x = t.plusDays(1); while (x.dayOfWeek != d) x = x.plusDays(1); x }
            Regex("""^\d{4}-\d{2}-\d{2}$""").matches(w) -> runCatching { LocalDate.parse(w) }.getOrNull()
            Regex("""^\d{1,2}/\d{1,2}(/\d{2,4})?$""").matches(w) -> w.split('/').let { p -> runCatching { LocalDate.of(p.getOrNull(2)?.toInt()?.let { if (it < 100) it + 2000 else it } ?: t.year, p[1].toInt(), p[0].toInt()) }.getOrNull()?.let { if (p.size == 2 && it.isBefore(t)) it.plusYears(1) else it } }
            else -> null
        }
    }

    private fun clockApp(c: Ctx, i: Intent): Int = try { App.instance.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); 0 } catch (_: ActivityNotFoundException) { c.err("no clock app on this phone can take alarms"); 1 }

    // ---------- alarm / timer / remind ----------
    private val alarm = Simple("alarm", "set an alarm in the phone's clock", """Usage: alarm <time> [label…] [--days mon,tue,…]
  alarm 6:30                 alarm 6:30am --days mon,tue,wed,thu,fri
  alarm 18:00 gym            alarm next     (when the next alarm rings)
  alarm rm 6:30              turn off the 6:30 alarm
Times: 6 · 6:30 · 06:30 · 6am · 6:30pm · 18:00""", comp = { listOf("next", "rm", "--days") }) { a, c ->
        when (a.firstOrNull()) {
            null, "next", "ls" -> {
                val n = App.instance.getSystemService(android.app.AlarmManager::class.java).nextAlarmClock
                if (n == null) { c.out("no alarm set"); 1 } else { c.out("next alarm: ${LocalDateTime.ofInstant(Instant.ofEpochMilli(n.triggerTime), zone).format(DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.US))}"); 0 }
            }
            "rm", "off", "dismiss" -> {
                val t = a.getOrNull(1)?.let { clock(it) } ?: return@Simple 2.also { c.err("alarm rm <time>") }
                clockApp(c, Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
                    .putExtra(AlarmClock.EXTRA_HOUR, t.hour).putExtra(AlarmClock.EXTRA_MINUTES, t.minute).putExtra(AlarmClock.EXTRA_IS_PM, t.hour >= 12))
            }
            else -> {
                val o = Args(a); val t = o.positional.firstOrNull()?.let { clock(it) } ?: return@Simple 2.also { c.err("alarm: time like 6:30, 6am or 18:00") }
                val days = o.str("days")?.split(',')?.mapNotNull { d -> DayOfWeek.values().firstOrNull { it.name.lowercase().startsWith(d.trim().lowercase().take(3)) }?.let { it.value % 7 + 1 } }
                val i = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, t.hour).putExtra(AlarmClock.EXTRA_MINUTES, t.minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                o.positional.drop(1).joinToString(" ").takeIf { it.isNotBlank() }?.let { i.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
                if (!days.isNullOrEmpty()) i.putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(days))
                clockApp(c, i).also { if (it == 0) c.out("alarm ${t}${if (days.isNullOrEmpty()) "" else " on ${o.str("days")}"}") }
            }
        }
    }

    private val timer = Simple("timer", "countdown timer in the phone's clock", "Usage: timer <10m|1h30m|90s|45> [label…]") { a, c ->
        val s = a.firstOrNull()?.let { duration(it) }?.takeIf { it in 1..86_400 } ?: return@Simple 2.also { c.err("timer: length like 10m, 1h30m or 90s (max 24h)") }
        val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, s.toInt()).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        a.drop(1).joinToString(" ").takeIf { it.isNotBlank() }?.let { i.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
        clockApp(c, i).also { if (it == 0) c.out("timer ${a[0]} — rings at ${LocalTime.now().plusSeconds(s).format(DateTimeFormatter.ofPattern("HH:mm"))}") }
    }

    /** remind uses the phone's clock, so it rings even after a restart (at jobs live only while cli-ui runs). */
    private val remind = Simple("remind", "remind me at a time, or in a while", """Usage: remind <time> <text…> · remind in <10m> <text…>
  remind 18:00 call the bank       one alarm today (tomorrow if 18:00 has passed), labelled
  remind in 20m take the cake out  a labelled timer""") { a, c ->
        if (a.firstOrNull() == "in") {
            a.getOrNull(1)?.let { duration(it) }?.takeIf { it in 1..86_400 } ?: return@Simple 2.also { c.err("remind in <10m|1h30m> <text> (up to 24h)") }
            return@Simple c.exec("timer ${a[1]} " + a.drop(2).joinToString(" ") { dev.cliui.core.Lexer.quote(it) })
        }
        val t = a.firstOrNull()?.let { clock(it) } ?: return@Simple 2.also { c.err("remind <time> <text> · remind in <10m> <text>") }
        val text = a.drop(1).joinToString(" ").ifBlank { return@Simple 2.also { c.err("remind: what should I remind you of?") } }
        c.exec("alarm $t ${dev.cliui.core.Lexer.quote(text)}")
    }

    // ---------- calendar ----------
    private suspend fun cal(a: List<String>, c: Ctx): Int {
        val cr = App.instance.contentResolver
        fun events(from: LocalDate, days: Long) = buildList {
            val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
            android.content.ContentUris.appendId(b, from.atStartOfDay(zone).toInstant().toEpochMilli()); android.content.ContentUris.appendId(b, from.plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli())
            cr.query(b.build(), arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.TITLE, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION), null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { q ->
                while (q.moveToNext()) add(listOf(q.getLong(0).toString(), q.getLong(1).toString(), q.getString(2) ?: "(no title)", q.getInt(3).toString(), q.getString(4) ?: ""))
            }
        }
        fun agenda(from: LocalDate, days: Long) {
            val l = events(from, days); if (l.isEmpty()) { c.out("no events in the next $days days"); return }
            var last: LocalDate? = null
            l.forEach { (id, begin, title, allDay, where) ->
                val t = Instant.ofEpochMilli(begin.toLong()).atZone(if (allDay == "1") ZoneId.of("UTC") else zone)
                if (t.toLocalDate() != last) { last = t.toLocalDate(); c.out(t.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)), Tone.ACCENT) }
                c.out("  ${if (allDay == "1") "all day" else t.format(DateTimeFormatter.ofPattern("HH:mm")).padEnd(7)} $title${if (where.isNotBlank()) " @ $where" else ""}  #$id")
            }
        }
        val sub = a.firstOrNull()
        if (sub == null || sub in setOf("add", "rm", "ls")) {
            if (!Perms.need(c, "cal", Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) return 1
        }
        when (sub) {
            null -> { month(c, LocalDate.now()); c.out(""); agenda(LocalDate.now(), 7); return 0 }
            "ls" -> { agenda(LocalDate.now(), a.getOrNull(1)?.toLongOrNull() ?: 14); return 0 }
            "add" -> {
                // cal add <title…> <day> [time] [--for 1h] [--at place]
                val o = Args(a.drop(1)); val w = o.positional.toMutableList()
                var time: LocalTime? = null; var day: LocalDate? = null
                w.lastOrNull()?.let { clock(it) }?.let { time = it; w.removeAt(w.lastIndex) }
                w.lastOrNull()?.let { date(it) }?.let { day = it; w.removeAt(w.lastIndex) }
                if (day == null && time == null) return 2.also { c.err("cal add <title> <today|tomorrow|mon|25/12> [HH:MM] [--for 1h] [--at place]") }
                val title = w.joinToString(" ").ifBlank { return 2.also { c.err("cal add: give a title") } }
                val d = day ?: LocalDate.now(); val tm = time; val len = o.str("for")?.let { duration(it) } ?: 3600
                val calId = cr.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID), "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR} AND ${CalendarContract.Calendars.VISIBLE} = 1", null, "${CalendarContract.Calendars.IS_PRIMARY} DESC")?.use { if (it.moveToFirst()) it.getLong(0) else null }
                    ?: return 1.also { c.err("cal: no calendar you can write to — add a Google account or a local calendar") }
                val v = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calId); put(CalendarContract.Events.TITLE, title); o.str("at")?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }
                    if (tm == null) { put(CalendarContract.Events.ALL_DAY, 1); put(CalendarContract.Events.EVENT_TIMEZONE, "UTC"); val s = d.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(); put(CalendarContract.Events.DTSTART, s); put(CalendarContract.Events.DTEND, s + 86_400_000) }
                    else { put(CalendarContract.Events.EVENT_TIMEZONE, zone.id); val s = d.atTime(tm).atZone(zone).toInstant().toEpochMilli(); put(CalendarContract.Events.DTSTART, s); put(CalendarContract.Events.DTEND, s + len * 1000) }
                }
                val uri = cr.insert(CalendarContract.Events.CONTENT_URI, v) ?: return 1.also { c.err("cal: could not save") }
                c.out("added #${uri.lastPathSegment}: $title · ${d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.US))}${tm?.let { " $it" } ?: " (all day)"}"); return 0
            }
            "rm" -> {
                val id = a.getOrNull(1)?.trimStart('#')?.toLongOrNull() ?: return 2.also { c.err("cal rm <#id> — ids are shown by cal ls") }
                return if (cr.delete(android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null) > 0) 0.also { c.out("removed #$id") } else 1.also { c.err("cal: no event #$id") }
            }
            else -> { // cal [month] [year] like util-linux cal
                val m = a[0].toIntOrNull(); val y = a.getOrNull(1)?.toIntOrNull() ?: LocalDate.now().year
                if (m == null || m !in 1..12) { if (m != null && m > 12 && a.size == 1) { (1..12).forEach { month(c, LocalDate.of(m, it, 1)); c.out("") }; return 0 }; c.err("cal: cal · cal 3 2027 · cal 2027 · cal ls · cal add · cal rm"); return 2 }
                month(c, LocalDate.of(y, m, 1)); return 0
            }
        }
    }

    private fun month(c: Ctx, d: LocalDate) {
        val first = d.withDayOfMonth(1); val today = LocalDate.now()
        c.out("${first.month.getDisplayName(TextStyle.FULL, Locale.US)} ${first.year}".let { " ".repeat((20 - it.length) / 2) + it }, Tone.ACCENT)
        c.out("Mo Tu We Th Fr Sa Su")
        val sb = StringBuilder("   ".repeat(first.dayOfWeek.value - 1)); var x = first
        while (x.month == first.month) {
            sb.append(x.dayOfMonth.toString().padStart(2)).append(if (x == today) "*" else " ")   // * marks today
            if (x.dayOfWeek == DayOfWeek.SUNDAY) { c.out(sb.toString().trimEnd()); sb.clear() }
            x = x.plusDays(1)
        }
        if (sb.isNotBlank()) c.out(sb.toString().trimEnd())
    }

    // ---------- todo (todo.txt in your home folder) ----------
    private fun todo(a: List<String>, c: Ctx, app: App): Int {
        val f = File(app.fs.homeDir, "todo.txt"); val l = if (f.exists()) f.readLines().filter { it.isNotBlank() }.toMutableList() else mutableListOf()
        fun save() = f.writeText(l.joinToString("\n", postfix = if (l.isEmpty()) "" else "\n"))
        fun n(i: String?) = i?.toIntOrNull()?.minus(1)?.takeIf { it in l.indices }
        when (a.firstOrNull()) {
            null, "ls" -> { if (l.isEmpty()) c.out("nothing to do") else l.forEachIndexed { i, t -> c.out("${(i + 1).toString().padStart(2)} ${if (t.startsWith("x ")) "✓ " + t.drop(2) else "· $t"}", if (t.startsWith("x ")) Tone.DIM else Tone.NORMAL) }; return 0 }
            "add", "a" -> { val t = a.drop(1).joinToString(" ").ifBlank { c.stdin.joinToString(" ") }.ifBlank { return 2.also { c.err("todo add <text>") } }; l += t; save(); c.out("${l.size} · $t"); return 0 }
            "done", "do", "x" -> { val i = n(a.getOrNull(1)) ?: return 2.also { c.err("todo done <n>") }; if (!l[i].startsWith("x ")) l[i] = "x ${l[i]}"; save(); c.out("✓ ${l[i].drop(2)}"); return 0 }
            "undo" -> { val i = n(a.getOrNull(1)) ?: return 2.also { c.err("todo undo <n>") }; l[i] = l[i].removePrefix("x "); save(); return 0 }
            "rm", "del" -> { val i = n(a.getOrNull(1)) ?: return 2.also { c.err("todo rm <n>") }; c.out("removed: ${l.removeAt(i)}"); save(); return 0 }
            "clear" -> { val k = l.count { it.startsWith("x ") }; l.removeAll { it.startsWith("x ") }; save(); c.out("$k done item(s) removed"); return 0 }
            else -> return todo(listOf("add") + a, c, app)
        }
    }

    // ---------- media ----------
    private fun players(): List<MediaController> = runCatching {
        App.instance.getSystemService(MediaSessionManager::class.java).getActiveSessions(ComponentName(App.instance, dev.cliui.notify.NotifListener::class.java))
    }.getOrDefault(emptyList())

    private val playerctl = Simple("playerctl", "control music and video playing in any app", """Usage: playerctl [play|pause|play-pause|next|previous|stop|status|metadata|-l]
  works with any app that shows media controls (Spotify, YouTube Music, VLC, podcasts…)""", aliases = listOf("music"), comp = { listOf("play", "pause", "play-pause", "next", "previous", "stop", "status", "metadata", "-l") }) { a, c ->
        val ps = players()
        if (ps.isEmpty()) return@Simple 1.also { c.err(if (dev.cliui.notify.NotifListener.instance == null) "playerctl: needs Notification access — setup" else "No players found") }
        if (a.firstOrNull() == "-l") { ps.forEach { c.out(it.packageName) }; return@Simple 0 }
        val p = ps.first(); val t = p.transportControls
        when (a.firstOrNull() ?: "status") {
            "play" -> t.play(); "pause" -> t.pause(); "stop" -> t.stop(); "next" -> t.skipToNext(); "previous", "prev" -> t.skipToPrevious()
            "play-pause", "toggle" -> if (p.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
            "status" -> c.out(when (p.playbackState?.state) { PlaybackState.STATE_PLAYING -> "Playing"; PlaybackState.STATE_PAUSED -> "Paused"; else -> "Stopped" })
            "metadata" -> p.metadata?.let { m -> c.out("${m.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: ""} — ${m.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: ""}  (${p.packageName})") } ?: c.out("(nothing)")
            else -> return@Simple 2.also { c.err("playerctl: unknown command ${a[0]}") }
        }
        0
    }

    // ---------- weather (Open-Meteo, no account) ----------
    private val wmo = mapOf(0 to "clear", 1 to "mostly clear", 2 to "partly cloudy", 3 to "cloudy", 45 to "fog", 48 to "fog", 51 to "light drizzle", 53 to "drizzle", 55 to "heavy drizzle", 61 to "light rain", 63 to "rain", 65 to "heavy rain", 80 to "showers", 81 to "showers", 82 to "heavy showers", 95 to "thunderstorm", 96 to "thunderstorm, hail", 99 to "thunderstorm, hail", 71 to "light snow", 73 to "snow", 75 to "heavy snow")
    private suspend fun weather(a: List<String>, c: Ctx): Int {
        val (name, pos) = if (a.isNotEmpty()) Geo.search(a.joinToString(" "), null).firstOrNull()?.let { it.name to (it.lat to it.lon) } ?: return 1.also { c.err("weather: no place called ${a.joinToString(" ")}") }
            else { if (!Perms.need(c, "weather", Manifest.permission.ACCESS_COARSE_LOCATION)) return 1; "here" to (Navigator.here() ?: return 1.also { c.err("weather: no location yet — try weather <city>") }) }
        val j = runCatching { withContext(Dispatchers.IO) { JSONObject(URL("https://api.open-meteo.com/v1/forecast?latitude=${pos.first}&longitude=${pos.second}&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=3").readText()) } }
            .getOrElse { return 1.also { c.err("weather: can't reach the weather service (${it.javaClass.simpleName})") } }
        val cur = j.getJSONObject("current"); val d = j.getJSONObject("daily")
        c.out("$name: ${cur.getDouble("temperature_2m").toInt()}°C (feels ${cur.getDouble("apparent_temperature").toInt()}°) · ${wmo[cur.getInt("weather_code")] ?: "?"} · humidity ${cur.getInt("relative_humidity_2m")}% · wind ${cur.getDouble("wind_speed_10m").toInt()} km/h", Tone.ACCENT)
        for (i in 0 until d.getJSONArray("time").length()) {
            val day = LocalDate.parse(d.getJSONArray("time").getString(i)).let { if (i == 0) "Today" else if (i == 1) "Tomorrow" else it.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US) }
            c.out("  ${day.padEnd(9)} ${d.getJSONArray("temperature_2m_min").getDouble(i).toInt()}–${d.getJSONArray("temperature_2m_max").getDouble(i).toInt()}°C  ${(wmo[d.getJSONArray("weather_code").getInt(i)] ?: "?").padEnd(16)} rain ${d.getJSONArray("precipitation_probability_max").optInt(i)}%")
        }
        return 0
    }

    fun register(r: Registry, app: App) {
        r.add(alarm, timer, remind, playerctl,
            Simple("cal", "calendar: month view, your events, add / remove", """Usage: cal · cal 3 2027 · cal 2027 · cal ls [days] · cal add <title> <day> [time] [--for 1h] [--at place] · cal rm <#id>
  cal                        this month + the next 7 days of events
  cal add dentist tomorrow 10:30 --for 30m
  cal add mom's birthday 25/12          (all day)
Days: today · tomorrow · mon…sun · 25/12 · 2026-12-25""", aliases = listOf("calendar"), comp = { listOf("ls", "add", "rm") }) { a, c -> cal(a, c) },
            Simple("todo", "to-do list (a plain file: ~/todo.txt)", "Usage: todo · todo add <text> · todo done <n> · todo undo <n> · todo rm <n> · todo clear (removes done)\n  it is a plain file: cat ~/todo.txt · nano ~/todo.txt · grep bank ~/todo.txt", comp = { listOf("add", "done", "undo", "rm", "clear") }) { a, c -> todo(a, c, app) },
            Simple("calc", "calculator: + - * / ^ ( ) %, sqrt…", """Usage: calc <expression>
  calc 2500 * 18%      calc 18% of 2500     calc 2500 + 18%  (adds 18%)
  calc (12.5+7)*3      calc sqrt(2)         calc 2^10        calc 7 mod 3
  echo 3*4 | calc""") { a, c ->
                val e = a.joinToString(" ").ifBlank { c.stdin.joinToString(" ") }.ifBlank { return@Simple 2.also { c.err("calc <expression>") } }
                runCatching { c.out(Calc.format(Calc.eval(e))) }.fold({ 0 }, { c.err("calc: ${it.message}"); 1 })
            },
            Simple("weather", "weather now and the next 3 days", "Usage: weather [city]\n  weather · weather pune · weather \"new delhi\"") { a, c -> weather(a, c) },
        )
    }
}
