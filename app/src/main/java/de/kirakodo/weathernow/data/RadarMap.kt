package de.kirakodo.weathernow.data

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.zip.Inflater
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * DWD-Radarraster (RV, polar-stereographisch, 1100 x 1200 km) selbst auf die Karte bringen.
 * Die Eckpunkte des Rasters sind bekannt, daraus berechnen wir Pixel <-> Koordinaten.
 */
object RadolanGrid {
    private const val R = 6370.04
    private val L0 = 10.0 * PI / 180
    private val S60 = sin(60.0 * PI / 180)
    private const val X_LEFT = -541.985
    private const val X_RIGHT = 554.55
    private const val Y_TOP = -3609.33
    private const val Y_BOTTOM = -4808.725
    const val COLS = 1100
    const val ROWS = 1200

    private fun fwd(lat: Double, lon: Double): Pair<Double, Double> {
        val p = lat * PI / 180; val l = lon * PI / 180
        val m = (1 + S60) / (1 + sin(p))
        return R * m * cos(p) * sin(l - L0) to -R * m * cos(p) * cos(l - L0)
    }

    /** (row, col) als Kommazahl, Kante oben links = (0,0). */
    fun toPixel(lat: Double, lon: Double): Pair<Double, Double> {
        val (x, y) = fwd(lat, lon)
        return (Y_TOP - y) / (Y_TOP - Y_BOTTOM) * ROWS to (x - X_LEFT) / (X_RIGHT - X_LEFT) * COLS
    }

    fun toLatLon(row: Double, col: Double): Pair<Double, Double> {
        val x = X_LEFT + col / COLS * (X_RIGHT - X_LEFT)
        val y = Y_TOP - row / ROWS * (Y_TOP - Y_BOTTOM)
        val rho = sqrt(x * x + y * y)
        val lon = (L0 + atan2(x, -y)) * 180 / PI
        val lat = (PI / 2 - 2 * atan(rho / (R * (1 + S60)))) * 180 / PI
        return lat to lon
    }

    /**
     * Stützpunkte (lat/lon) eines Ausschnitts, zeilenweise (n+1) x (n+1). Das Raster ist gegenüber der Karte
     * gekrümmt: nur an den 4 Ecken aufgespannt läge der Regen in der Mitte gut 12 km zu weit südlich.
     */
    fun mesh(top: Int, left: Int, bottom: Int, right: Int, n: Int): List<Pair<Double, Double>> =
        (0..n).flatMap { r ->
            (0..n).map { c -> toLatLon(top + (bottom + 1.0 - top) * r / n, left + (right + 1.0 - left) * c / n) }
        }
}

class MapFrame(val time: Instant, val bitmap: Bitmap)

/** Ausschnitt: Bilder + Stützpunkte (lat/lon) für die Lage auf der Karte, siehe RadolanGrid.mesh. */
class RadarArea(val frames: List<MapFrame>, val mesh: List<Pair<Double, Double>>, val cached: Boolean = false)

object RadarMapRepository {
    private const val HALF = 230 // Pixel = km in jede Richtung
    const val MESH = 16 // Felder je Richtung, in denen das Bild auf die Karte gelegt wird

    /** Ordner für das zuletzt geladene Radar (offline zeigen), setzt WeatherNowApp. */
    @Volatile var cacheDir: java.io.File? = null
    private fun cacheFile() = cacheDir?.let { java.io.File(it, "radar_last.txt") }

    suspend fun load(lat: Double, lon: Double, snow: Boolean): RadarArea = withContext(Dispatchers.IO) {
        val (r, c) = RadolanGrid.toPixel(lat, lon)
        var top = (r.roundToInt() - HALF).coerceIn(0, RadolanGrid.ROWS - 1)
        var bottom = (r.roundToInt() + HALF).coerceIn(0, RadolanGrid.ROWS - 1)
        var left = (c.roundToInt() - HALF).coerceIn(0, RadolanGrid.COLS - 1)
        var right = (c.roundToInt() + HALF).coerceIn(0, RadolanGrid.COLS - 1)
        val now = Instant.now()
        val start = now.minus(35, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val end = now.plus(125, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val url = "https://api.brightsky.dev/radar?bbox=$top,$left,$bottom,$right&format=compressed" +
            "&date=${URLEncoder.encode(start.toString(), "UTF-8")}&last_date=${URLEncoder.encode(end.toString(), "UTF-8")}"
        var cached = false
        val text = try {
            RadarRepository.get(url).also { t ->
                // Für offline merken: erste Zeile = Ausschnitt, danach die Antwort
                runCatching { cacheFile()?.writeText("$top,$left,$bottom,$right\n$t") }
            }
        } catch (e: Exception) {
            // Kein Internet: zuletzt geladenes Radar zeigen (mit seinem eigenen Ausschnitt)
            val saved = runCatching { cacheFile()?.takeIf { it.exists() }?.readText() }.getOrNull() ?: throw e
            val head = saved.substringBefore('\n').split(',').mapNotNull { it.toIntOrNull() }
            if (head.size != 4) throw e
            top = head[0]; left = head[1]; bottom = head[2]; right = head[3]
            cached = true
            saved.substringAfter('\n')
        }
        val json = JSONObject(text)
        val arr = json.getJSONArray("radar")
        val h = bottom - top + 1
        val w = right - left + 1
        val frames = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val t = OffsetDateTime.parse(o.getString("timestamp")).toInstant()
            MapFrame(t, toBitmap(decode(o.getString("precipitation_5")), w, h, snow))
        }.sortedBy { it.time }
        RadarArea(frames, RadolanGrid.mesh(top, left, bottom, right, MESH), cached)
    }

    private fun decode(b64: String): ShortArray {
        val raw = Base64.decode(b64, Base64.DEFAULT)
        val inf = Inflater().apply { setInput(raw) }
        val out = ByteArrayOutputStream(raw.size * 8)
        val buf = ByteArray(65536)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(buf, 0, n)
        }
        inf.end()
        val bytes = out.toByteArray()
        return ShortArray(bytes.size / 2) { i -> ((bytes[2 * i].toInt() and 0xFF) or ((bytes[2 * i + 1].toInt() and 0xFF) shl 8)).toShort() }
    }

    /** Stützpunkte mm/h -> Farbe (ARGB): weiches Hellblau, kräftiges Blau, dunkler Kern. */
    private val STOPS = floatArrayOf(0.1f, 0.2f, 0.45f, 1f, 3f, 8f, 20f, 50f)
    private val COLS = arrayOf(
        intArrayOf(0, 120, 205, 255), // nur weicher Rand, unter 0,2 mm/h zählt nicht als Regen
        intArrayOf(95, 105, 203, 255), // leichter Regen muss auf der Karte erkennbar sein
        intArrayOf(130, 80, 200, 255),
        intArrayOf(180, 50, 165, 255),
        intArrayOf(205, 40, 125, 255),
        intArrayOf(220, 35, 80, 225),
        intArrayOf(230, 45, 30, 140),
        intArrayOf(235, 95, 10, 60),
    )

    private fun color(mmh: Float, stops: FloatArray, logs: FloatArray, cols: Array<IntArray>): Int {
        if (mmh < stops[0]) return 0
        val l = kotlin.math.ln(mmh)
        var i = 0
        while (i < stops.size - 2 && l > logs[i + 1]) i++
        val f = ((l - logs[i]) / (logs[i + 1] - logs[i])).coerceIn(0f, 1f)
        val a = cols[i]; val b = cols[i + 1]
        fun mix(k: Int) = (a[k] + (b[k] - a[k]) * f).roundToInt()
        return (mix(0) shl 24) or (mix(1) shl 16) or (mix(2) shl 8) or mix(3)
    }

    /** Box-Weichzeichner (zeilen- und spaltenweise), zweimal angewendet = fast Gauß. */
    private fun blur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        val n = 2 * r + 1
        for (y in 0 until h) {
            var sum = 0f
            for (x in -r..r) sum += src[y * w + x.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[y * w + x] = sum / n
                sum += src[y * w + (x + r + 1).coerceAtMost(w - 1)] - src[y * w + (x - r).coerceAtLeast(0)]
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            for (y in -r..r) sum += tmp[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / n
                sum += tmp[(y + r + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - r).coerceAtLeast(0) * w + x]
            }
        }
        return out
    }

    private fun toBitmap(v: ShortArray, w: Int, h: Int, @Suppress("UNUSED_PARAMETER") snow: Boolean): Bitmap {
        var mm = FloatArray(w * h)
        for (i in 0 until minOf(mm.size, v.size)) {
            val raw = v[i].toInt() and 0xFFFF
            // 2500+ = Fehlwert/kein Radar
            val v0 = if (raw >= 2500) 0f else raw * 0.12f
            // Störechos/Hauch unter 0,2 mm/h = kein Regen = keine Farbe
            mm[i] = if (v0 < 0.2f) 0f else v0
        }
        val r = RemoteConfig.radarBlur
        if (r > 0) mm = blur(blur(mm, w, h, r), w, h, r)
        val (stops, cols) = RemoteConfig.radarColors() ?: (STOPS to COLS)
        val logs = FloatArray(stops.size) { kotlin.math.ln(stops[it]) }
        // Am Rand des Radarbildes weich ausblenden statt hart abschneiden
        val fade = 24f
        val px = IntArray(w * h) { i ->
            val c = color(mm[i], stops, logs, cols)
            val x = i % w; val y = i / w
            val d = minOf(minOf(x, w - 1 - x), minOf(y, h - 1 - y)).toFloat()
            if (c == 0 || d >= fade) c else {
                val a = ((c ushr 24) * (d / fade)).toInt()
                (a shl 24) or (c and 0xFFFFFF)
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
