package dev.cliui.nav

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import android.speech.tts.TextToSpeech
import dev.cliui.App
import dev.cliui.R
import dev.cliui.core.Args
import dev.cliui.core.Ctx
import dev.cliui.core.Registry
import dev.cliui.core.Simple
import dev.cliui.core.Tone
import dev.cliui.sys.Perms
import dev.cliui.term.Hub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder

/** Places (Photon / OpenStreetMap) and routes (Valhalla / OpenStreetMap). Servers are configurable. */
object Geo {
    data class Place(val name: String, val address: String, val lat: Double, val lon: Double)
    data class Step(val text: String, val meters: Double, val lat: Double, val lon: Double)
    data class Route(val km: Double, val min: Double, val toll: Boolean, val steps: List<Step>)

    suspend fun search(q: String, near: Pair<Double, Double>?): List<Place> = withContext(Dispatchers.IO) {
        val bias = near?.let { "&lat=${it.first}&lon=${it.second}" } ?: ""
        val j = JSONObject(URL("${App.instance.store.cfg("geocode.server")}/api/?q=${URLEncoder.encode(q, "UTF-8")}&limit=6$bias").readText())
        val f = j.getJSONArray("features")
        (0 until f.length()).map { i -> val o = f.getJSONObject(i); val p = o.getJSONObject("properties"); val c = o.getJSONObject("geometry").getJSONArray("coordinates")
            Place(p.optString("name", q), listOf("street", "district", "city", "postcode").mapNotNull { k -> p.optString(k).ifEmpty { null } }.joinToString(", "), c.getDouble(1), c.getDouble(0)) }
    }

    suspend fun route(pts: List<Pair<Double, Double>>, avoidTolls: Boolean, shortest: Boolean, mode: String): List<Route> = withContext(Dispatchers.IO) {
        val costing = when (mode) { "walk" -> "pedestrian"; "bike" -> "bicycle"; else -> "auto" }
        val body = JSONObject().put("locations", JSONArray(pts.map { JSONObject().put("lat", it.first).put("lon", it.second) }))
            .put("costing", costing).put("alternates", 2).put("units", "kilometers")
            .put("costing_options", JSONObject().put(costing, JSONObject().put("use_tolls", if (avoidTolls) 0.0 else 0.5).put("shortest", shortest)))
        val conn = URL("${App.instance.store.cfg("route.server")}/route").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true; conn.setRequestProperty("Content-Type", "application/json"); conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val j = JSONObject(conn.inputStream.bufferedReader().readText())
        (listOf(j.getJSONObject("trip")) + (j.optJSONArray("alternates")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).getJSONObject("trip") } } ?: emptyList())).map { t ->
            val s = t.getJSONObject("summary"); val legs = t.getJSONArray("legs")
            val steps = (0 until legs.length()).flatMap { li -> val m = legs.getJSONObject(li).getJSONArray("maneuvers"); (0 until m.length()).map { k -> val x = m.getJSONObject(k); Step(x.getString("instruction"), x.getDouble("length") * 1000, 0.0, 0.0) } }
            Route(s.getDouble("length"), s.getDouble("time") / 60, s.optBoolean("has_toll"), steps)
        }
    }
}

/** Turn-by-turn: GPS fixes from LocationManager (no Google services), voice from TextToSpeech, text lines in the nav window. */
object Navigator {
    var route: Geo.Route? = null; var dest = ""; private var step = 0; private var walked = 0.0; private var last: Location? = null
    private var tts: TextToSpeech? = null
    var voice = true

    @SuppressLint("MissingPermission")
    fun here(): Pair<Double, Double>? = App.instance.getSystemService(LocationManager::class.java).let { lm -> (lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER))?.let { it.latitude to it.longitude } }
    fun statusLine() = route?.let { r -> "🧭 $dest ${"%.1f".format((r.km * 1000 - walked).coerceAtLeast(0.0) / 1000)} km" }

    fun start(r: Geo.Route, to: String) {
        route = r; dest = to; step = 0; walked = 0.0; last = null
        if (tts == null) tts = TextToSpeech(App.instance) {}
        App.instance.startForegroundService(Intent(App.instance, NavService::class.java))
        say("Starting. ${r.steps.firstOrNull()?.text ?: ""}")
    }
    fun stop() { route = null; App.instance.stopService(Intent(App.instance, NavService::class.java)); Hub.printTo("nav", "navigation stopped", Tone.DIM) }

    fun onFix(l: Location) {
        val r = route ?: return
        last?.let { walked += it.distanceTo(l) }; last = l
        var acc = 0.0; var i = 0; while (i < r.steps.size && acc + r.steps[i].meters < walked) { acc += r.steps[i].meters; i++ }
        if (i != step && i < r.steps.size) { step = i; say(r.steps[i].text) }
        if (walked >= r.km * 1000 - 25) { say("You have arrived at $dest"); stop() }
    }
    private fun say(t: String) { Hub.printTo("nav", "${java.time.LocalTime.now().withNano(0)}  $t", Tone.ACCENT); if (voice) tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "nav") }
}

/** Keeps GPS and voice alive with the screen off (foreground service, type location). */
class NavService : Service(), LocationListener {
    override fun onBind(i: Intent?): IBinder? = null
    @SuppressLint("MissingPermission")
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java); nm.createNotificationChannel(NotificationChannel("nav", getString(R.string.nav_channel), NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "nav").setSmallIcon(R.drawable.ic_fg).setContentTitle("Navigating to ${Navigator.dest}").setOngoing(true).build()
        startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        getSystemService(LocationManager::class.java).requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 3f, this)
        return START_STICKY
    }
    override fun onLocationChanged(l: Location) = Navigator.onFix(l)
    override fun onDestroy() { getSystemService(LocationManager::class.java).removeUpdates(this); super.onDestroy() }
}

object NavCommands {
    private suspend fun place(c: Ctx, q: String): Geo.Place? {
        if (q in setOf("here", "me")) return Navigator.here()?.let { Geo.Place("here", "", it.first, it.second) }
        App.instance.store.get("places", q.lowercase())?.split(',')?.let { return Geo.Place(q, "saved place", it[0].toDouble(), it[1].toDouble()) }
        val l = Geo.search(q, Navigator.here()); if (l.size <= 1) return l.firstOrNull()
        l.forEachIndexed { i, p -> c.out("  ${i + 1}) ${p.name} — ${p.address}") }
        return l.getOrNull((c.ask("which #: ", (1..l.size).map { "$it" }).toIntOrNull() ?: 0) - 1)
    }

    private suspend fun plan(a: List<String>, c: Ctx): Pair<Geo.Route, String>? {
        val o = Args(a); val vias = mutableListOf<String>(); var i = 0; val pos = mutableListOf<String>()
        while (i < a.size) { when (a[i]) { "--via", "via" -> { vias += a.getOrElse(i + 1) { "" }; i++ }; "--avoid" -> i++; "--shortest", "--fastest", "--walk", "--bike", "--car", "--no-toll", "--avoid-tolls" -> {}; else -> pos += a[i] }; i++ }
        if (pos.isEmpty()) return null.also { c.err("where to?") }
        val to = place(c, pos.last()) ?: return null.also { c.err("no place '${pos.last()}' — geocode ${pos.last()}") }
        val from = if (pos.size > 1) place(c, pos.dropLast(1).joinToString(" ")) else place(c, "here")
        from ?: return null.also { c.err("no GPS fix yet — try again outdoors, or give a From place") }
        val pts = listOf(from) + vias.mapNotNull { place(c, it) } + to
        val avoid = o.has("no-toll") || o.has("avoid-tolls") || (a.indexOf("--avoid").let { it >= 0 && a.getOrNull(it + 1)?.startsWith("toll") == true })
        val rs = Geo.route(pts.map { it.lat to it.lon }, avoid, o.has("shortest"), when { o.has("walk") -> "walk"; o.has("bike") -> "bike"; else -> "car" })
        c.out("${from.name} → ${pts.drop(1).joinToString(" → ") { it.name }}")
        rs.forEachIndexed { k, r -> c.out("${if (k == 0) "*" else " "} ${"%5.1f".format(r.km)} km  ${r.min.toInt().toString().padStart(3)} min  ${if (r.toll) "toll" else "no toll"}${if (k == 0) "  ← chosen" else ""}", if (k == 0) Tone.OK else Tone.NORMAL) }
        return rs.firstOrNull()?.let { it to to.name }
    }

    fun register(r: Registry, app: App) {
        r.add(
            Simple("whereami", "your position (GPS)") { _, c -> if (!Perms.need(c, "location", Manifest.permission.ACCESS_FINE_LOCATION)) 1 else Navigator.here()?.let { c.out("%.5f° N  %.5f° E".format(it.first, it.second)); 0 } ?: 1.also { c.err("no fix yet") } },
            Simple("geocode", "find places and their coordinates", "geocode \"<place or address>\"") { a, c -> Geo.search(a.joinToString(" "), Navigator.here()).forEachIndexed { i, p -> c.out("${i + 1}  ${p.name.padEnd(30)} %.5f,%.5f\n   ${p.address}".format(p.lat, p.lon)) }; 0 },
            Simple("route", "compare routes without starting (from current location by default)", "route [from] <to> [--via <place>]… [--avoid tolls] [--shortest] [--walk|--bike]", window = "map") { a, c -> if (!Perms.need(c, "location", Manifest.permission.ACCESS_FINE_LOCATION)) 1 else if (plan(a, c) == null) 1 else 0.also { c.dim("start it: nav ${a.joinToString(" ")} &") } },
            Simple("nav", "turn-by-turn navigation, voice + text", "nav <to> [--via p] [--avoid tolls] [&]   (& keeps it running in the background)\nnav status · nav stop · nav voice on|off · fg nav · kill %nav", window = "nav") { a, c ->
                when (a.firstOrNull()) {
                    null, "status" -> { Navigator.statusLine()?.let { c.out(it) } ?: c.dim("not navigating · nav <place>"); 0 }
                    "stop" -> { Navigator.stop(); 0 }
                    "voice" -> { Navigator.voice = a.getOrNull(1) != "off"; 0 }
                    else -> { if (!Perms.need(c, "location", Manifest.permission.ACCESS_FINE_LOCATION)) return@Simple 1; val (rt, name) = plan(a, c) ?: return@Simple 1; Navigator.start(rt, name); rt.steps.take(3).forEach { c.out("  ${it.text}") }; 0 }
                }
            },
            Simple("places", "saved places: places add home · places", "places [add <name> | rm <name>]") { a, c ->
                when (a.firstOrNull()) { "add" -> { val h = Navigator.here() ?: return@Simple 1; app.store.put("places", a.getOrElse(1) { "home" }, "${h.first},${h.second}"); c.ok("saved ${a.getOrElse(1) { "home" }} here"); 0 }; "rm" -> { app.store.remove("places", a.getOrElse(1) { "" }); 0 }; else -> { app.store.map("places").forEach { (k, v) -> c.out("$k\t$v") }; 0 } }
            },
        )
    }
}
