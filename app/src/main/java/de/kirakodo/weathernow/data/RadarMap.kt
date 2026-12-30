package de.kirakodo.weathernow.data

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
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

/** Ein Radarbild: Stärke je Pixel als Stufe 0..255 (siehe RadarColors) und der Regen am Ort in mm/h (null = Ort außerhalb). */
class MapFrame(val time: Instant, val level: ByteArray, val here: Float?)

/**
 * Ausschnitt: Bilder + Stützpunkte (lat/lon) für die Lage auf der Karte, siehe RadolanGrid.mesh.
 * flows[i] = Zugbahn von Bild i zu Bild i+1 an diesen Stützpunkten (siehe RadarFlow).
 */
class RadarArea(
    val frames: List<MapFrame>, val w: Int, val h: Int, val mesh: List<Pair<Double, Double>>,
    val flows: List<FloatArray>, val cached: Boolean = false,
) {
    /** Bildpaar und Anteil (0..1) für einen Zeitpunkt, damit die Karte zwischen zwei Bildern nicht springt. */
    fun at(epochSec: Double): Pair<Int, Float> {
        if (frames.size < 2) return 0 to 0f
        val i = (frames.indexOfLast { it.time.epochSecond <= epochSec }).coerceIn(0, frames.size - 2)
        val t0 = frames[i].time.epochSecond; val t1 = frames[i + 1].time.epochSecond
        return i to ((epochSec - t0) / (t1 - t0).coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
    }
}

/** Farben für den Regen auf der Karte. Stufe 0 = trocken, 1..255 = 0,1 bis 50 mm/h (logarithmisch). */
object RadarColors {
    private val STOPS = floatArrayOf(0.1f, 0.2f, 0.45f, 1f, 3f, 8f, 20f, 50f)
    private val SPAN = ln(500f)
    fun mmh(level: Int): Float = if (level <= 0) 0f else 0.1f * exp((level - 1) / 254f * SPAN)
    fun level(mmh: Float): Int = if (mmh < 0.1f) 0 else (1 + ln(mmh / 0.1f) / SPAN * 254).roundToInt().coerceAtMost(255)

    // Deckkraft, Rot, Grün, Blau je Stützpunkt. Unter 0,2 mm/h nur weicher Rand, leichter Regen muss erkennbar sein.
    private fun c(a: Int, r: Int, g: Int, b: Int) = intArrayOf(a, r, g, b)
    private val BLUE_DARK = arrayOf(c(0, 60, 140, 190), c(125, 64, 150, 205), c(168, 72, 176, 236), c(205, 96, 208, 255), c(225, 120, 240, 235), c(235, 255, 214, 92), c(240, 255, 122, 60), c(245, 236, 50, 110))
    private val BLUE_LIGHT = arrayOf(c(0, 120, 180, 250), c(125, 120, 185, 250), c(168, 85, 160, 250), c(195, 45, 120, 245), c(215, 30, 75, 215), c(230, 95, 40, 190), c(235, 190, 30, 150), c(240, 225, 30, 70))
    private val CLASSIC = arrayOf(c(0, 60, 170, 120), c(125, 64, 176, 120), c(168, 70, 200, 110), c(200, 130, 220, 80), c(220, 250, 220, 60), c(235, 255, 150, 40), c(240, 240, 60, 50), c(245, 200, 40, 170))

    /** Farbtabelle (ARGB) für alle 256 Stufen. */
    fun table(classic: Boolean, lightMap: Boolean): IntArray {
        val cols = if (classic) CLASSIC else if (lightMap) BLUE_LIGHT else BLUE_DARK
        return IntArray(256) { l ->
            if (l == 0) 0 else {
                val m = mmh(l)
                var i = 0
                while (i < STOPS.size - 2 && m > STOPS[i + 1]) i++
                val f = (ln(m / STOPS[i]) / ln(STOPS[i + 1] / STOPS[i])).coerceIn(0f, 1f)
                fun mix(k: Int) = (cols[i][k] + (cols[i + 1][k] - cols[i][k]) * f).roundToInt()
                (mix(0) shl 24) or (mix(1) shl 16) or (mix(2) shl 8) or mix(3)
            }
        }
    }

    /** Radarbild einfärben, am Rand weich ausblenden statt hart abschneiden. */
    fun bitmap(frame: MapFrame, w: Int, h: Int, table: IntArray): Bitmap {
        val fade = 24
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val c = table[frame.level[i].toInt() and 0xFF]
            if (c == 0) continue
            val d = minOf(minOf(x, w - 1 - x), minOf(y, h - 1 - y))
            px[i] = if (d >= fade) c else ((c ushr 24) * d / fade shl 24) or (c and 0xFFFFFF)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}

/**
 * Wohin zieht der Regen von einem Radarbild zum nächsten? Erst die gemeinsame Verschiebung des ganzen Bildes,
 * dann örtlich verfeinert. Damit gleitet der Regen auf der Karte, statt alle 5 Minuten zu springen.
 */
object RadarFlow {
    private const val NODES = 8
    private const val MAX = 12 // Pixel = km je 5 Min und Richtung
    private const val LOCAL = 3
    private const val WIN = 32
    private val FEATURE = FloatArray(256) { ln(1 + 5 * RadarColors.mmh(it)) }

    /** (n+1) x (n+1) Stützpunkte zeilenweise, je (dx, dy) in Pixeln. n = Vielfaches von NODES. */
    fun estimate(a: ByteArray, b: ByteArray, w: Int, h: Int, n: Int): FloatArray {
        fun fa(y: Int, x: Int) = FEATURE[a[y * w + x].toInt() and 0xFF]
        fun fb(y: Int, x: Int) = FEATURE[b[y * w + x].toInt() and 0xFF]
        var gx = 0; var gy = 0; var best = Float.MAX_VALUE
        if (w > 4 * MAX && h > 4 * MAX) for (dy in -MAX..MAX step 2) for (dx in -MAX..MAX step 2) {
            var e = 0f
            for (y in MAX until h - MAX step 4) for (x in MAX until w - MAX step 4) { val d = fa(y, x) - fb(y + dy, x + dx); e += d * d }
            e = (e + 1e-3f) * (1 + .0005f * (dx * dx + dy * dy)) // ohne klares Muster (oder ohne Regen) stehen bleiben
            if (e < best) { best = e; gx = dx; gy = dy }
        }
        val m = NODES + 1
        val node = FloatArray(m * m * 2)
        val side = 2 * LOCAL + 1
        val err = FloatArray(side * side)
        for (i in 0 until m) for (j in 0 until m) {
            val cy = i * (h - 1) / NODES; val cx = j * (w - 1) / NODES
            val ys = maxOf(cy - WIN, 0) until minOf(cy + WIN, h); val xs = maxOf(cx - WIN, 0) until minOf(cx + WIN, w)
            var wet = 0; var all = 0
            for (y in ys step 2) for (x in xs step 2) { all++; if (fa(y, x) > .7f) wet++ }
            var fx = gx.toFloat(); var fy = gy.toFloat()
            if (wet > all * .03f) {
                var bi = 0
                for (k in err.indices) {
                    val dy = k / side - LOCAL; val dx = k % side - LOCAL
                    var e = 0f
                    for (y in ys step 2) { val yy = (y + gy + dy).coerceIn(0, h - 1); for (x in xs step 2) { val d = fa(y, x) - fb(yy, (x + gx + dx).coerceIn(0, w - 1)); e += d * d } }
                    err[k] = e / all + .002f * (dx * dx + dy * dy)
                    if (err[k] < err[bi]) bi = k
                }
                val dy = bi / side - LOCAL; val dx = bi % side - LOCAL
                fx += dx; fy += dy
                // Bruchteile eines Pixels aus den Nachbarwerten
                fun sub(l: Float, c: Float, r: Float): Float { val z = l - 2 * c + r; return if (z > 1e-6f) (.5f * (l - r) / z).coerceIn(-.5f, .5f) else 0f }
                if (dx > -LOCAL && dx < LOCAL) fx += sub(err[bi - 1], err[bi], err[bi + 1])
                if (dy > -LOCAL && dy < LOCAL) fy += sub(err[bi - side], err[bi], err[bi + side])
            }
            node[(i * m + j) * 2] = fx; node[(i * m + j) * 2 + 1] = fy
        }
        // Glätten, dann auf das feinere Kartengitter bringen
        val smooth = FloatArray(node.size)
        for (i in 0 until m) for (j in 0 until m) for (k in 0..1) {
            var s = 0f
            for (di in -1..1) for (dj in -1..1) s += node[((i + di).coerceIn(0, NODES) * m + (j + dj).coerceIn(0, NODES)) * 2 + k] * (2 - kotlin.math.abs(di)) * (2 - kotlin.math.abs(dj))
            smooth[(i * m + j) * 2 + k] = s / 16
        }
        val out = FloatArray((n + 1) * (n + 1) * 2)
        for (r in 0..n) for (c in 0..n) for (k in 0..1) {
            val y = r.toFloat() * NODES / n; val x = c.toFloat() * NODES / n
            val i = y.toInt().coerceAtMost(NODES - 1); val j = x.toInt().coerceAtMost(NODES - 1)
            fun at(ii: Int, jj: Int) = smooth[(ii * m + jj) * 2 + k]
            val top = at(i, j) + (at(i, j + 1) - at(i, j)) * (x - j); val bot = at(i + 1, j) + (at(i + 1, j + 1) - at(i + 1, j)) * (x - j)
            out[(r * (n + 1) + c) * 2 + k] = top + (bot - top) * (y - i)
        }
        return out
    }
}

object RadarMapRepository {
    private const val HALF = 230 // Pixel = km in jede Richtung
    private const val BLUR = 2 // Weichzeichner in Pixeln
    const val MESH = 16 // Felder je Richtung, in denen das Bild auf die Karte gelegt wird

    /** Ordner für das zuletzt geladene Radar (offline zeigen), setzt WeatherNowApp. */
    @Volatile var cacheDir: java.io.File? = null
    private fun cacheFile() = cacheDir?.let { java.io.File(it, "radar_last.txt") }

    /**
     * drizzle = eine Station bestätigt gerade schwachen Regen: dann zeigt die Karte im Umkreis des Ortes auch die
     * schwachen Echos, die sonst als Störung ausgeblendet werden. So passt das Bild zur Meldung.
     */
    suspend fun load(lat: Double, lon: Double, drizzle: Boolean = false): RadarArea = withContext(Dispatchers.IO) {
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
        val y = floor(r).toInt() - top; val x = floor(c).toInt() - left
        coroutineScope {
            val frames = (0 until arr.length()).map { i ->
                async(Dispatchers.Default) {
                    val o = arr.getJSONObject(i)
                    val time = OffsetDateTime.parse(o.getString("timestamp")).toInstant()
                    val mm = rain(decode(o.getString("precipitation_5")), w, h)
                    // wie in der Meldung: höchstens 30 Min voraus
                    if (drizzle && !time.isAfter(now.plus(30, ChronoUnit.MINUTES))) liftDrizzle(mm, w, h, x, y)
                    // Regen am Ort: stärkster Wert im Umkreis von 1 km, vor dem Weichzeichnen
                    for (i in mm.indices) if (mm[i] < 0f) mm[i] = 0f
                    val here = if (y in 1 until h - 1 && x in 1 until w - 1) (-1..1).maxOf { dy -> (-1..1).maxOf { dx -> mm[(y + dy) * w + x + dx] } } else null
                    val soft = blur(blur(mm, w, h, BLUR), w, h, BLUR)
                    MapFrame(time, ByteArray(w * h) { RadarColors.level(soft[it]).toByte() }, here)
                }
            }.awaitAll().sortedBy { it.time }
            val flows = frames.zipWithNext().map { (a, b) -> async(Dispatchers.Default) { RadarFlow.estimate(a.level, b.level, w, h, MESH) } }.awaitAll()
            RadarArea(frames, w, h, RadolanGrid.mesh(top, left, bottom, right, MESH), flows, cached)
        }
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

    /** Schwache Echos (ab 0,1 mm/h) im Umkreis von 25 km um den Ort als leichten Regen werten. */
    internal fun liftDrizzle(mm: FloatArray, w: Int, h: Int, cx: Int, cy: Int, radius: Int = 25) {
        for (y in maxOf(cy - radius, 0)..minOf(cy + radius, h - 1)) for (x in maxOf(cx - radius, 0)..minOf(cx + radius, w - 1)) {
            if ((x - cx) * (x - cx) + (y - cy) * (y - cy) > radius * radius) continue
            val i = y * w + x
            if (mm[i] < 0f) mm[i] = 0.2f
        }
    }

    /** Rohwerte -> mm/h. Schwache Echos unter 0,2 mm/h werden negativ gemerkt (siehe liftDrizzle) und sonst nicht gezeigt. */
    private fun rain(v: ShortArray, w: Int, h: Int): FloatArray {
        val mm = FloatArray(w * h)
        for (i in 0 until minOf(mm.size, v.size)) {
            val raw = v[i].toInt() and 0xFFFF
            // 2500+ = Fehlwert/kein Radar
            val v0 = if (raw >= 2500) 0f else raw * 0.12f
            // Störechos/Hauch unter 0,2 mm/h = kein Regen = keine Farbe
            mm[i] = if (v0 >= 0.2f) v0 else if (v0 >= 0.1f) -v0 else 0f
        }
        return mm
    }
}
