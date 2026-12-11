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
}

class MapFrame(val time: Instant, val bitmap: Bitmap)

/** Ausschnitt: Bilder + die 4 Ecken (lat/lon) oben-links, oben-rechts, unten-rechts, unten-links. */
class RadarArea(val frames: List<MapFrame>, val corners: List<Pair<Double, Double>>)

object RadarMapRepository {
    private const val HALF = 160 // Pixel = km in jede Richtung

    suspend fun load(lat: Double, lon: Double, snow: Boolean): RadarArea = withContext(Dispatchers.IO) {
        val (r, c) = RadolanGrid.toPixel(lat, lon)
        val top = (r.roundToInt() - HALF).coerceIn(0, RadolanGrid.ROWS - 1)
        val bottom = (r.roundToInt() + HALF).coerceIn(0, RadolanGrid.ROWS - 1)
        val left = (c.roundToInt() - HALF).coerceIn(0, RadolanGrid.COLS - 1)
        val right = (c.roundToInt() + HALF).coerceIn(0, RadolanGrid.COLS - 1)
        val now = Instant.now()
        val start = now.minus(35, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val end = now.plus(125, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val url = "https://api.brightsky.dev/radar?bbox=$top,$left,$bottom,$right&format=compressed" +
            "&date=${URLEncoder.encode(start.toString(), "UTF-8")}&last_date=${URLEncoder.encode(end.toString(), "UTF-8")}"
        val json = JSONObject(RadarRepository.get(url))
        val arr = json.getJSONArray("radar")
        val h = bottom - top + 1
        val w = right - left + 1
        val frames = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val t = OffsetDateTime.parse(o.getString("timestamp")).toInstant()
            MapFrame(t, toBitmap(decode(o.getString("precipitation_5")), w, h, snow))
        }.sortedBy { it.time }
        val corners = listOf(
            RadolanGrid.toLatLon(top.toDouble(), left.toDouble()),
            RadolanGrid.toLatLon(top.toDouble(), right + 1.0),
            RadolanGrid.toLatLon(bottom + 1.0, right + 1.0),
            RadolanGrid.toLatLon(bottom + 1.0, left.toDouble()),
        )
        RadarArea(frames, corners)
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

    /** Farben wie im Vorbild-Screenshot: Blautöne, transparent, sehr stark = rot. */
    private val RAIN = intArrayOf(
        0x9E8CCBFF.toInt(), 0xB46FB4FF.toInt(), 0xC84A90FF.toInt(), 0xD82F6BF5.toInt(), 0xE62338C8.toInt(), 0xEBE0405A.toInt(),
    )
    private val SNOW = intArrayOf(
        0x64E6E0FF, 0x96D2C8FF.toInt(), 0xB4B8A6FF.toInt(), 0xCC9F86FF.toInt(), 0xDC8063F0.toInt(), 0xE6E0405A.toInt(),
    )

    private fun color(mmh: Float, snow: Boolean): Int {
        // Blau wie in der Legende, auch bei Schnee (Schnee steht in der Vorhersage als Text)
        val p = RAIN
        return when {
            mmh < 0.2f -> 0
            mmh < 0.5f -> p[0]
            mmh < 1f -> p[1]
            mmh < 2f -> p[2]
            mmh < 5f -> p[3]
            mmh < 10f -> p[4]
            else -> p[5]
        }
    }

    private fun toBitmap(v: ShortArray, w: Int, h: Int, snow: Boolean): Bitmap {
        val px = IntArray(w * h)
        for (i in 0 until minOf(px.size, v.size)) px[i] = color((v[i].toInt() and 0xFFFF) * 0.12f, snow)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
