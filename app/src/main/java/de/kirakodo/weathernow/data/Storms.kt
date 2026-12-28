package de.kirakodo.weathernow.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Entfernungen und Richtungen auf der Erdkugel (km, Grad). */
object Geo {
    private const val R = 6371.0
    private fun rad(d: Double) = d * PI / 180

    fun km(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val a = sin(rad(lat2 - lat1) / 2).let { it * it } + cos(rad(lat1)) * cos(rad(lat2)) * sin(rad(lon2 - lon1) / 2).let { it * it }
        return 2 * R * asin(sqrt(a).coerceAtMost(1.0))
    }

    /** Richtung von Punkt 1 nach Punkt 2, 0 = Nord, 90 = Ost. */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dl = rad(lon2 - lon1)
        val y = sin(dl) * cos(rad(lat2))
        val x = cos(rad(lat1)) * sin(rad(lat2)) - sin(rad(lat1)) * cos(rad(lat2)) * cos(dl)
        return (atan2(y, x) * 180 / PI + 360) % 360
    }

    fun move(lat: Double, lon: Double, dir: Double, km: Double): Pair<Double, Double> {
        val d = km / R; val b = rad(dir); val p = rad(lat)
        val p2 = asin(sin(p) * cos(d) + cos(p) * sin(d) * cos(b))
        val l2 = rad(lon) + atan2(sin(b) * sin(d) * cos(p), cos(d) - sin(p) * sin(p2))
        return p2 * 180 / PI to l2 * 180 / PI
    }

    private val WHERE = listOf("nördlich", "nordöstlich", "östlich", "südöstlich", "südlich", "südwestlich", "westlich", "nordwestlich")
    private val TOWARDS = listOf("Norden", "Nordosten", "Osten", "Südosten", "Süden", "Südwesten", "Westen", "Nordwesten")
    private fun octant(dir: Double) = ((dir / 45).roundToInt() % 8 + 8) % 8
    fun where(dir: Double) = WHERE[octant(dir)]
    fun towards(dir: Double) = TOWARDS[octant(dir)]
}

/** Ein Gewitter (DWD NowCastMIX). [track] = bisherige Zugbahn, neueste Position zuerst. */
class StormCell(
    val id: String, val lat: Double, val lon: Double, val speedKmh: Double, val heading: Double,
    val level: Int, val track: List<Pair<Double, Double>>, val timeMillis: Long,
) {
    val label get() = when (level) { 4 -> "Extremes Gewitter"; 3 -> "Schweres Gewitter"; 2 -> "Starkes Gewitter"; else -> "Gewitter" }

    /** Position zu einem Zeitpunkt, geradlinig weitergerechnet. */
    fun at(millis: Long): Pair<Double, Double> =
        Geo.move(lat, lon, heading, speedKmh * (millis - timeMillis) / 3_600_000.0)
}

class StormWarning(val title: String, val level: Int, val rings: List<List<Pair<Double, Double>>>)

class StormData(val timeMillis: Long, val cells: List<StormCell>)

/** Lage eines Gewitters zu einem Ort: jetzt und am nächsten Punkt seiner Zugbahn (höchstens 90 Min voraus). */
class StormApproach(val cell: StormCell, val km: Double, val dir: Double, val inMin: Int, val closestKm: Double) {
    /** Zieht (fast) über den Ort. */
    val hits get() = closestKm <= Storms.HIT_KM && inMin <= 60
}

/** Treffpunkt neben der Zugbahn: dort sieht man das Gewitter vorbeiziehen, statt hineinzufahren. */
class StormTarget(val lat: Double, val lon: Double, val driveMin: Int)

/**
 * Gewitter vom Deutschen Wetterdienst (maps.dwd.de, frei, alle 5 Min): Position, Zugrichtung, Tempo, Stärke.
 * Abgefragt wird immer das ganze Gebiet (Deutschland und Umgebung), es werden keine Koordinaten übertragen.
 */
object Storms {
    const val HIT_KM = 10.0
    /** Abstand des Treffpunkts zur Zugbahn. */
    const val SAFE_KM = 12.0
    private const val WFS = "https://maps.dwd.de/geoserver/dwd/wfs?service=WFS&version=2.0.0&request=GetFeature&outputFormat=application/json"

    /** Blitze der letzten 15 Min als Bild, Ausschnitt in Web-Mercator. */
    private const val MX0 = 334111.0
    private const val MY0 = 5700000.0
    private const val MX1 = 1892431.0
    private const val MY1 = 7500000.0
    const val LIGHTNING_URL = "https://maps.dwd.de/geoserver/dwd/wms?service=WMS&version=1.3.0&request=GetMap&layers=dwd:Blitzdichte&styles=" +
        "&format=image/png&transparent=true&crs=EPSG:3857&bbox=334111,5700000,1892431,7500000&width=780&height=900"
    val lightningCorners: List<Pair<Double, Double>> by lazy {
        listOf(MX0 to MY1, MX1 to MY1, MX1 to MY0, MX0 to MY0).map { (x, y) ->
            (2 * kotlin.math.atan(kotlin.math.exp(y / 6378137.0)) - PI / 2) * 180 / PI to x / 6378137.0 * 180 / PI
        }
    }

    suspend fun load(): StormData = withContext(Dispatchers.IO) {
        val now = Instant.now()
        // auf 5 Min gerundet, damit der Zwischenspeicher greift
        val since = Instant.ofEpochSecond(now.epochSecond / 300 * 300).minus(35, ChronoUnit.MINUTES)
        val url = "$WFS&typeNames=dwd:Gewittercluster&CQL_FILTER=" + URLEncoder.encode("ONSET AFTER $since", "UTF-8")
        parse(Http.cachedText(url, 90_000L), now)
    }

    suspend fun warnings(): List<StormWarning> = withContext(Dispatchers.IO) {
        val url = "$WFS&typeNames=dwd:Warnungen_Gemeinden_vereinigt&propertyName=EVENT,SEVERITY,ONSET,EXPIRES,THE_GEOM&CQL_FILTER=" +
            URLEncoder.encode("EVENT LIKE '%GEWITTER%' OR SEVERITY IN ('Severe','Extreme')", "UTF-8")
        parseWarnings(Http.cachedText(url, 4 * 60_000L), Instant.now())
    }

    private fun time(s: String?): Instant? = runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()

    /** DWD-Warncodes: 31 Gewitter, 33–38 starkes, 40–49 schweres, ab 90 extremes Gewitter. */
    fun level(code: Int) = when { code >= 90 -> 4; code >= 40 -> 3; code >= 33 -> 2; else -> 1 }

    /**
     * Nur der neueste 5-Minuten-Lauf zählt. Ohne Gewitter liefert der DWD eine leere Zeile pro Lauf;
     * fehlt auch die, sind die Daten veraltet: dann Fehler statt „keine Gewitter“.
     */
    fun parse(json: String, now: Instant): StormData {
        val arr = JSONObject(json).getJSONArray("features")
        val rows = (0 until arr.length()).map { arr.getJSONObject(it) }
        val newest = rows.mapNotNull { time(it.getJSONObject("properties").optString("ONSET")) }.maxOrNull()
        if (newest == null || newest.isBefore(now.minus(30, ChronoUnit.MINUTES))) error("Keine aktuellen Gewitterdaten")
        val cells = rows.mapNotNull { f ->
            val p = f.getJSONObject("properties")
            val g = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            if (time(p.optString("ONSET")) != newest || g.length() < 2) return@mapNotNull null
            val lon = g.getDouble(0); val lat = g.getDouble(1)
            if (lat == 0.0 && lon == 0.0) return@mapNotNull null
            // SDIR = Richtung, aus der das Gewitter kommt (wie beim Wind)
            val from = p.optDouble("SDIR", Double.NaN)
            val speed = p.optDouble("SSPEED", Double.NaN)
            val moving = !from.isNaN() && !speed.isNaN() && speed > 0
            StormCell(
                p.optString("ID"), lat, lon, if (moving) speed else 0.0, if (moving) (from + 180) % 360 else 0.0,
                level(p.optInt("II", 31)), p.optJSONObject("HIST")?.optJSONArray("coordinates")?.let(::ring).orEmpty(), newest.toEpochMilli(),
            )
        }
        return StormData(newest.toEpochMilli(), cells)
    }

    private fun ring(a: JSONArray): List<Pair<Double, Double>> =
        (0 until a.length()).map { val c = a.getJSONArray(it); c.getDouble(1) to c.getDouble(0) }

    fun parseWarnings(json: String, now: Instant): List<StormWarning> {
        val arr = JSONObject(json).getJSONArray("features")
        return (0 until arr.length()).mapNotNull { i ->
            val f = arr.getJSONObject(i)
            val p = f.getJSONObject("properties")
            if (time(p.optString("ONSET"))?.isAfter(now.plusSeconds(7200)) == true) return@mapNotNull null
            if (time(p.optString("EXPIRES"))?.isBefore(now) == true) return@mapNotNull null
            val g = f.optJSONObject("geometry") ?: return@mapNotNull null
            val c = g.getJSONArray("coordinates")
            val polys = if (g.optString("type") == "Polygon") listOf(c) else (0 until c.length()).map { c.getJSONArray(it) }
            val level = when (p.optString("SEVERITY")) { "Extreme" -> 4; "Severe" -> 3; "Moderate" -> 2; else -> 1 }
            StormWarning(p.optString("EVENT"), level, polys.flatMap { poly -> (0 until poly.length()).map { ring(poly.getJSONArray(it)) } })
        }.sortedBy { it.level }
    }

    fun approach(cell: StormCell, lat: Double, lon: Double, nowMillis: Long): StormApproach {
        val (cLat, cLon) = cell.at(nowMillis)
        val km = Geo.km(lat, lon, cLat, cLon)
        val dir = Geo.bearing(lat, lon, cLat, cLon)
        // ebene Rechnung um den Ort: Lage und Geschwindigkeit des Gewitters
        val x = km * sin(dir * PI / 180); val y = km * cos(dir * PI / 180)
        val vx = cell.speedKmh * sin(cell.heading * PI / 180); val vy = cell.speedKmh * cos(cell.heading * PI / 180)
        val v2 = vx * vx + vy * vy
        val h = if (v2 < 1) 0.0 else (-(x * vx + y * vy) / v2).coerceIn(0.0, 1.5)
        return StormApproach(cell, km, dir, (h * 60).roundToInt(), hypot(x + vx * h, y + vy * h))
    }

    /** Alle Gewitter, das nächste zuerst. */
    fun around(d: StormData, lat: Double, lon: Double, nowMillis: Long): List<StormApproach> =
        d.cells.map { approach(it, lat, lon, nowMillis) }.sortedBy { it.km }

    /**
     * Wohin fahren? Das Gewitter zieht während der Fahrt weiter, darum zum Punkt, an dem es bei der Ankunft
     * sein wird, [SAFE_KM] neben der Zugbahn auf der Seite des Fahrers. null = in 90 Min nicht erreichbar.
     */
    fun target(cell: StormCell, lat: Double, lon: Double, nowMillis: Long): StormTarget? {
        fun point(min: Double): Pair<Double, Double> {
            val (pLat, pLon) = cell.at(nowMillis + (min * 60_000).toLong())
            val toUser = Geo.bearing(pLat, pLon, lat, lon)
            if (cell.speedKmh < 5) return Geo.move(pLat, pLon, toUser, SAFE_KM)
            val right = (toUser - cell.heading + 360) % 360 < 180
            return Geo.move(pLat, pLon, cell.heading + if (right) 90 else -90, SAFE_KM)
        }
        // früheste Minute, in der man vor dem Gewitter (oder gleichzeitig) dort ist: Umweg 1,3, im Schnitt 70 km/h
        for (m in 5..90 step 5) {
            val (tLat, tLon) = point(m.toDouble())
            if (Geo.km(lat, lon, tLat, tLon) * 1.3 / 70 * 60 <= m) return StormTarget(tLat, tLon, m)
        }
        return null
    }

    /** Alles für die Karte; Blitze und Warnungen dürfen fehlen, die Gewitter nicht. */
    class MapData(val storms: StormData, val warnings: List<StormWarning>?, val lightning: ByteArray?)

    suspend fun loadMap(): MapData = coroutineScope {
        val w = async { runCatching { warnings() }.getOrNull() }
        val l = async(Dispatchers.IO) { runCatching { Http.bytes(LIGHTNING_URL, "image/png") }.getOrNull() }
        MapData(load(), w.await(), l.await())
    }
}
