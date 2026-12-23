package de.kirakodo.weathernow.data

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Amtliche, freie Quellen für Österreich und die Schweiz (ohne Schlüssel, CC BY 4.0):
 *  - MeteoSchweiz-Regenradar RZC: 1 km, alle 5 Min, reicht über die Schweiz hinaus bis Tirol.
 *    Es enthält nur Messungen, die Hochrechnung bis 2 Std. entsteht auf dem Handy (Zugbahn).
 *  - MeteoSchweiz-Messstationen: Niederschlag der letzten 10 Min
 *  - GeoSphere Austria Nowcast (INCA): Radar + Stationen + Modell, 1 km, 15-Min-Schritte
 * Jede Quelle gibt null zurück, wenn sie ausfällt oder den Ort nicht abdeckt.
 */
object AlpineSources {

    // ---- Österreich: GeoSphere-Nowcast ----

    /** minutes = mm/h pro Minute (0..120), NaN wo keine Daten; snow = null, wenn kein Niederschlag kommt. */
    class Nowcast(val minutes: FloatArray, val snow: Boolean?, val temperature: Double?)

    fun geosphere(lat: Double, lon: Double, now: Instant): Nowcast? = runCatching {
        val url = String.format(
            Locale.ROOT,
            "https://dataset.api.hub.geosphere.at/v1/timeseries/forecast/nowcast-v1-15min-1km?lat_lon=%.4f,%.4f&parameters=rr,pt,t2m",
            lat, lon,
        )
        parseGeosphere(Http.cachedText(url, 4 * 60_000L), now)
    }.getOrNull()

    fun parseGeosphere(text: String, now: Instant): Nowcast? {
        val j = JSONObject(text)
        val ts = j.getJSONArray("timestamps")
        val ends = LongArray(ts.length()) { OffsetDateTime.parse(ts.getString(it)).toEpochSecond() }
        val p = j.getJSONArray("features").getJSONObject(0).getJSONObject("properties").getJSONObject("parameters")
        fun row(key: String): DoubleArray? = p.optJSONObject(key)?.optJSONArray("data")
            ?.let { a -> DoubleArray(a.length()) { a.optDouble(it, Double.NaN) } }?.takeIf { it.size == ends.size }
        val rr = row("rr") ?: return null
        val cur = ends.indexOfFirst { it > now.epochSecond }
        // Veraltet (Dienst hängt) oder kein Wert für jetzt -> Quelle weglassen
        if (cur < 0 || ends[cur] - now.epochSecond > 1800 || rr[cur].isNaN()) return null
        // Wert = Summe (mm) der 15 Min bis zum Zeitstempel -> mm/h in der Mitte des Abschnitts, dazwischen linear
        val mid = LongArray(ends.size) { ends[it] - 450 }
        val minutes = FloatArray(Refiner.MINUTES) { m ->
            val s = now.epochSecond + m * 60L
            if (s > ends.last()) return@FloatArray Float.NaN
            val i = mid.indexOfLast { it <= s }
            when {
                i < 0 -> rr[0] * 4
                i == rr.size - 1 -> rr[i] * 4
                else -> { val k = (s - mid[i]).toDouble() / (mid[i + 1] - mid[i]); (rr[i] * (1 - k) + rr[i + 1] * k) * 4 }
            }.toFloat()
        }
        // Art: 1 = Regen, 3 = gefrierender Regen, 5 = Schnee, 7 = Schneeregen, 255 = trocken
        val soon = ends.indices.filter { it >= cur && ends[it] <= now.epochSecond + 8100 }
        val wet = row("pt")?.let { pt -> soon.filter { rr[it] >= 0.03 && pt[it] != 255.0 && !pt[it].isNaN() }.map { pt[it].toInt() } }.orEmpty()
        val snow = if (wet.isEmpty()) null else wet.count { it == 5 || it == 7 } * 2 >= wet.size
        return Nowcast(minutes, snow, row("t2m")?.get(cur)?.takeIf { !it.isNaN() })
    }

    // ---- Schweiz: Radar ----

    /** Ganzes Radarbild in mm/h (NaN = keine Abdeckung), Zeile 0 = Norden. */
    class SwissFrame(val time: Instant, val rows: Int, val cols: Int, val v: FloatArray) {
        fun at(y: Float, x: Float): Float {
            val yy = y.coerceIn(0f, rows - 1f); val xx = x.coerceIn(0f, cols - 1f)
            val y0 = floor(yy).toInt(); val x0 = floor(xx).toInt()
            val y1 = minOf(y0 + 1, rows - 1); val x1 = minOf(x0 + 1, cols - 1)
            val fy = yy - y0; val fx = xx - x0
            fun g(r: Int, c: Int) = v[r * cols + c].let { if (it.isNaN()) 0f else it }
            return (g(y0, x0) * (1 - fx) + g(y0, x1) * fx) * (1 - fy) + (g(y1, x0) * (1 - fx) + g(y1, x1) * fx) * fy
        }
    }

    private const val RADAR = "https://data.geo.admin.ch/ch.meteoschweiz.ogd-radar-precip"
    private const val ITEMS = "https://data.geo.admin.ch/api/stac/v1/collections/ch.meteoschweiz.ogd-radar-precip/items"
    private val DAY = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)
    private val STAMP = DateTimeFormatter.ofPattern("yyDDDHHmm").withZone(ZoneOffset.UTC)
    @Volatile private var suffix = "vl"
    private val frames = LinkedHashMap<Long, SwissFrame>()

    /**
     * Radar um den Ort mit Hochrechnung bis +2 Std. in 5-Min-Schritten, wie das DWD-Produkt aufgebaut.
     * null: kein aktuelles Bild oder Ort außerhalb der Radar-Abdeckung.
     */
    fun swissRadar(lat: Double, lon: Double, now: Instant): RadarData? = runCatching {
        val (last, before) = synchronized(frames) { latest(now) }
        project(last, before, lat, lon)
    }.getOrNull()

    /** Neuestes Bild und das von 10 Min davor (für die Zugbahn). */
    private fun latest(now: Instant): Pair<SwissFrame, SwissFrame?> {
        val slot = now.epochSecond / 300 * 300
        var last: SwissFrame? = null
        for (k in 0..3) { last = frame(slot - k * 300, suffix); if (last != null) break }
        if (last == null) {
            // Die zwei Buchstaben im Dateinamen können wechseln -> im Verzeichnis des Tages nachsehen
            for (day in listOf(now, now.minusSeconds(1200)).map { DAY.format(it) }.distinct()) {
                val text = runCatching { Http.text("$ITEMS/$day-ch") }.getOrNull() ?: continue
                val names = Regex("rzc(\\d{9})([a-z0-9]{2})\\.001\\.h5").findAll(text)
                    .map { it.groupValues[1] to it.groupValues[2] }.distinct().sortedByDescending { it.first }
                for ((stamp, sfx) in names.take(1)) {
                    val t = (0L..3L).map { slot - it * 300 }.firstOrNull { STAMP.format(Instant.ofEpochSecond(it)) == stamp } ?: continue
                    last = frame(t, sfx)
                    if (last != null) suffix = sfx
                }
                if (last != null) break
            }
        }
        val l = last ?: error("kein aktuelles Radarbild")
        return l to runCatching { frame(l.time.epochSecond - 600, suffix) }.getOrNull()
    }

    private fun frame(t: Long, sfx: String): SwissFrame? {
        frames[t]?.let { return it }
        val time = Instant.ofEpochSecond(t)
        val bytes = try {
            Http.bytes("$RADAR/${DAY.format(time)}-ch/rzc${STAMP.format(time)}$sfx.001.h5")
        } catch (e: Http.StatusException) {
            return null // noch nicht da (oder andere Endung)
        }
        val f = decode(bytes, time)
        frames[t] = f
        while (frames.size > 4) frames.remove(frames.keys.min())
        return f
    }

    fun decode(bytes: ByteArray, time: Instant): SwissFrame {
        val h = Hdf5(bytes)
        val g = h.grid("dataset1/data1/data")
        require(g.rows == 640 && g.cols == 710) { "Raster geändert" }
        fun num(k: String, d: Double) = h.attr("dataset1/data1/what", k) as? Double ?: d
        val gain = num("gain", 1.0); val offset = num("offset", 0.0)
        val nodata = num("nodata", Double.NaN); val undetect = num("undetect", 0.0)
        return SwissFrame(time, g.rows, g.cols, FloatArray(g.values.size) {
            val x = g.values[it]
            if (x.isNaN() || x == nodata) Float.NaN else if (x == undetect) 0f else (x * gain + offset).toFloat()
        })
    }

    /** WGS84 -> (Zeile, Spalte) im Radarraster (LV95, Ecke oben links = 2255000 / 1480000), Formel von swisstopo. */
    fun toPixel(lat: Double, lon: Double): Pair<Double, Double> {
        val p = (lat * 3600 - 169028.66) / 10000
        val l = (lon * 3600 - 26782.5) / 10000
        val e = 2600072.37 + 211455.93 * l - 10938.51 * l * p - 0.36 * l * p * p - 44.54 * l * l * l
        val n = 1200147.07 + 308807.95 * p + 3745.25 * l * l + 76.63 * p * p - 194.56 * l * l * p + 119.79 * p * p * p
        return (1480000 - n) / 1000 to (e - 2255000) / 1000
    }

    private const val HALF = 45 // Ausschnitt in km um den Ort

    fun project(last: SwissFrame, before: SwissFrame?, lat: Double, lon: Double): RadarData? {
        val (r, c) = toPixel(lat, lon)
        val cy = floor(r).toInt(); val cx = floor(c).toInt()
        if (cy !in 0 until last.rows || cx !in 0 until last.cols || last.v[cy * last.cols + cx].isNaN()) return null
        val move = before?.let { motion(it, last, cy, cx) } // Pixel pro 5 Minuten
        fun crop(f: SwissFrame, sy: Float, sx: Float) = Array(2 * HALF + 1) { y ->
            FloatArray(2 * HALF + 1) { x -> f.at(cy - HALF + y - sy, cx - HALF + x - sx) }
        }
        val list = ArrayList<RadarFrame>()
        if (before != null) list += RadarFrame(before.time, crop(before, 0f, 0f))
        val still = crop(last, 0f, 0f)
        for (k in 0..26) {
            val dy = (move?.first ?: 0f) * k; val dx = (move?.second ?: 0f) * k
            // Je weiter voraus, desto unsicherer: Umkreis mitteln (0,5 km je Schritt) und zum jetzigen Bild hin mischen.
            // Geometrisch gemischt, damit ein weggezogener Schauer auch wirklich als vorbei gilt.
            // Beides an echten Regentagen (10., 18., 19.12.2026) gegen "Bild bleibt stehen" geprüft: besser bei 15 bis 90 Min.
            val r = 0.5f * k
            val u = (k / 24f).coerceAtMost(1f)
            val grid = if (move == null || k == 0) still else {
                val c0 = crop(last, dy, dx)
                val sides = listOf(crop(last, dy - r, dx), crop(last, dy + r, dx), crop(last, dy, dx - r), crop(last, dy, dx + r))
                Array(c0.size) { y ->
                    FloatArray(c0.size) { x ->
                        val moved = (c0[y][x] * 2 + sides.sumOf { it[y][x].toDouble() }.toFloat()) / 6
                        ((moved + 0.02f).pow(1 - u) * (still[y][x] + 0.02f).pow(u) - 0.02f).coerceAtLeast(0f)
                    }
                }
            }
            list += RadarFrame(last.time.plusSeconds(k * 300L), grid)
        }
        return RadarData(list, HALF, HALF, move ?: (0f to 0f))
    }

    /**
     * Zugbahn der Regengebiete: welche Verschiebung bringt das ältere Bild am besten mit dem neuen zur Deckung?
     * Fenster ±90 km, bis etwa 115 km/h. null = zu wenig Regen für eine Aussage.
     */
    fun motion(a: SwissFrame, b: SwissFrame, cy: Int, cx: Int): Pair<Float, Float>? {
        val steps = (b.time.epochSecond - a.time.epochSecond) / 300f
        if (steps <= 0f) return null
        val w = 90; val max = 16
        // Stark gedämpfte Werte, damit einzelne kräftige Zellen nicht alles bestimmen
        fun prep(f: SwissFrame) = FloatArray(f.v.size) { val x = f.v[it]; if (x.isNaN() || x < 0.1f) 0f else sqrt(x) }
        val pa = prep(a); val pb = prep(b)
        val ys = max(max, cy - w)..minOf(b.rows - 1 - max, cy + w)
        val xs = max(max, cx - w)..minOf(b.cols - 1 - max, cx + w)
        if (ys.isEmpty() || xs.isEmpty()) return null
        if (ys.sumOf { y -> xs.count { x -> pb[y * b.cols + x] > 0f } } < 40) return null
        fun score(dy: Int, dx: Int): Float {
            var sum = 0f; var n = 0
            for (y in ys step 2) for (x in xs step 2) {
                val d = pb[y * b.cols + x] - pa[(y - dy) * b.cols + x - dx]
                sum += d * d; n++
            }
            return sum / n * (1f + 0.0005f * (dy * dy + dx * dx)) // im Zweifel die kleinere Bewegung
        }
        val s = HashMap<Pair<Int, Int>, Float>()
        for (dy in -max..max) for (dx in -max..max) s[dy to dx] = score(dy, dx)
        val (best, v) = s.minBy { it.value }
        // Zwischen den Pixeln verfeinern (Parabel durch die Nachbarwerte)
        fun fine(l: Float?, r: Float?): Float {
            if (l == null || r == null) return 0f
            val d = l - 2 * v + r
            return if (d <= 1e-9f) 0f else (0.5f * (l - r) / d).coerceIn(-0.5f, 0.5f)
        }
        val fy = fine(s[best.first - 1 to best.second], s[best.first + 1 to best.second])
        val fx = fine(s[best.first to best.second - 1], s[best.first to best.second + 1])
        return (best.first + fy) / steps to (best.second + fx) / steps
    }

    // ---- Schweiz: Messstationen ----

    /** Regnet es an der nächsten Station (höchstens 10 km)? null = keine Station oder keine frischen Werte. */
    fun swissStationWet(lat: Double, lon: Double, now: Instant): Boolean? {
        val near = STATIONS.map { it to km(lat, lon, it.second, it.third) }.filter { it.second <= 10.0 }.sortedBy { it.second }.take(2)
        for ((st, _) in near) runCatching {
            val id = st.first
            val url = "https://data.geo.admin.ch/ch.meteoschweiz.ogd-smn/$id/ogd-smn_${id}_t_now.csv"
            parseStation(Http.cachedText(url, 4 * 60_000L), now)?.let { return it > 0.0 }
        }
        return null
    }

    /** Neuester Niederschlagswert (mm in 10 Min), null wenn älter als 30 Min. */
    fun parseStation(csv: String, now: Instant): Double? {
        val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
        val col = lines.first().trim().split(';').indexOf("rre150z0")
        if (col < 0) return null
        for (line in lines.drop(1).takeLast(3).reversed()) {
            val f = line.trim().split(';')
            val v = f.getOrNull(col)?.toDoubleOrNull() ?: continue
            val t = LocalDateTime.parse(f[1], DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")).toEpochSecond(ZoneOffset.UTC)
            return v.takeIf { now.epochSecond - t in -600..1800 }
        }
        return null
    }

    // ---- Welche Quelle gilt wie stark? ----

    private val DWD_RADARS = listOf(47.8736 to 8.0036, 48.0421 to 10.2193, 48.1747 to 12.1018, 48.5853 to 9.7827, 49.5407 to 12.4028)
    private val SWISS_RADARS = listOf(47.2843 to 8.5120, 46.4251 to 6.0994, 46.0408 to 8.8332, 46.3706 to 7.4865, 46.8350 to 9.7945)

    /** 1 = gut im Radarbereich (bis 80 km), 0 = außerhalb (ab 150 km). */
    private fun cover(radars: List<Pair<Double, Double>>, lat: Double, lon: Double): Float =
        ((150.0 - radars.minOf { km(lat, lon, it.first, it.second) }) / 70.0).coerceIn(0.0, 1.0).toFloat()

    fun dwdCover(lat: Double, lon: Double) = cover(DWD_RADARS, lat, lon)
    fun swissCover(lat: Double, lon: Double) = cover(SWISS_RADARS, lat, lon)

    /** Anteil des GeoSphere-Nowcasts gegenüber dem Radar in Minute m. */
    fun geosphereWeight(region: Region, cover: Float, m: Int): Float {
        val late = (m / 120f).coerceIn(0f, 1f)
        return when (region) {
            // Österreich: GeoSphere kennt dort Radar, Berge und Stationen am besten; Radar liefert die 5-Min-Schärfe
            Region.AT -> 1f - cover * (0.5f - 0.25f * late)
            // Ostschweiz: das Schweizer Radar führt, GeoSphere hilft weiter hinten bei der Hochrechnung
            Region.CH -> 0.1f + 0.3f * late
        }
    }

    fun km(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dy = (lat1 - lat2) * 111.2
        val dx = (lon1 - lon2) * 111.2 * cos(Math.toRadians((lat1 + lat2) / 2))
        return sqrt(dy * dy + dx * dx)
    }

    // MeteoSchweiz-Stationen mit 10-Min-Niederschlag: Kürzel:Breite:Länge
    private val STATIONS by lazy {
        STATION_TEXT.split(' ').map { val p = it.split(':'); Triple(p[0], p[1].toDouble(), p[2].toDouble()) }
    }
    private const val STATION_TEXT =
        "abo:46.49:7.56 aig:46.33:6.92 alt:46.89:8.62 and:46.61:9.43 ant:46.63:8.58 arh:47.48:9.57 bas:47.54:7.58 beh:46.41:10.02 " +
        "ber:46.99:7.46 bez:47.56:8.23 bie:46.52:6.34 bla:46.42:7.83 brl:46.98:6.61 buf:46.65:10.27 bus:47.38:8.08 cdf:47.08:6.79 " +
        "cgi:46.40:6.23 chd:46.48:7.14 chu:46.87:9.53 cim:46.20:8.79 com:46.46:8.94 cov:46.42:9.82 crm:47.05:7.06 dav:46.81:9.84 " +
        "dem:47.35:7.35 dis:46.71:8.85 dol:46.42:6.10 ebk:47.27:9.11 ego:47.18:8.00 ein:47.13:8.76 elm:46.92:9.18 eng:46.82:8.41 " +
        "evo:46.11:7.51 fah:47.42:6.94 fre:46.84:6.58 gih:46.85:8.19 gla:47.03:9.07 goe:47.36:7.97 gra:46.77:7.11 grc:46.20:7.84 " +
        "gre:47.18:7.42 grh:46.57:8.33 gsb:45.87:7.17 gue:46.65:8.62 gut:47.60:9.28 gve:46.25:6.13 hai:47.65:9.02 hll:47.70:8.47 " +
        "hoe:47.37:8.94 int:46.67:7.87 klo:47.48:8.54 kop:47.12:7.61 lag:46.94:7.81 lei:47.60:8.19 lug:46.00:8.96 luz:47.04:8.30 " +
        "mag:46.16:8.93 mer:46.73:8.17 moe:47.57:7.88 mub:46.97:7.28 mve:46.30:7.46 nap:47.00:7.94 neu:47.00:6.95 oro:46.57:6.86 " +
        "otl:46.17:8.79 pay:46.81:6.94 pil:46.98:8.25 pio:46.51:8.69 plf:46.75:7.27 pma:46.58:9.53 psi:47.54:8.23 puy:46.51:6.67 " +
        "rag:47.02:9.50 reh:47.43:8.52 rob:46.35:10.06 roe:46.44:8.51 rue:47.43:7.88 sae:47.25:9.34 sam:46.53:9.88 sbe:46.46:9.18 " +
        "sbo:45.84:8.93 scu:46.79:10.28 sha:47.69:8.62 sio:46.22:7.33 sma:47.38:8.57 smm:46.60:10.43 spf:46.95:8.01 stg:47.43:9.40 " +
        "tae:47.48:8.90 ulr:46.50:8.31 vab:46.76:9.55 vad:47.13:9.52 vis:46.30:7.84 wae:47.22:8.68 wyn:47.26:7.79 zer:46.03:7.75"
}
