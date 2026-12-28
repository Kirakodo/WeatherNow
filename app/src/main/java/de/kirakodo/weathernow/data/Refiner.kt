package de.kirakodo.weathernow.data

import java.time.Duration
import java.time.Instant
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-Device-KI (Stufe 1), läuft komplett offline auf dem Handy:
 *  1. Bewegungsschätzung: vergleicht die letzten beiden gemessenen Radarbilder (Block-Matching)
 *     und berechnet, wohin die Regenzellen ziehen.
 *  2. Eigene Hochrechnung: schiebt das neueste Messbild minütlich entlang dieser Zugbahn.
 *  3. Mischung: kurzfristig zählt die eigene Hochrechnung stärker, später die DWD-Vorhersage.
 *  4. Umgebung: wertet 3x3 km um den Standort aus (Rand-Effekte, Pixel-Rauschen).
 *  5. Lernen: Schwelle und Sicherheit passen sich über "Regnet es gerade?" an deinen Ort an.
 */
object Refiner {
    const val MINUTES = 121
    private const val MAX_SHIFT = 8

    /** Einfache Variante: nur der Standort-Pixel, linear auf Minuten interpoliert. */
    fun plain(d: RadarData, now: Instant): FloatArray =
        FloatArray(MINUTES) { m -> sampleTime(d, now.plusSeconds(m * 60L)) { g -> at(g, d.cy.toFloat(), d.cx.toFloat()) } }

    fun refine(d: RadarData, now: Instant, threshold: Float, hitRate: Float): Pair<FloatArray, Int> {
        val observed = d.frames.filter { !it.time.isAfter(now) }
        val motion = d.motion ?: if (observed.size >= 2) estimateMotion(observed[observed.size - 2].grid, observed.last().grid) else null
        val last = observed.lastOrNull()

        var disagreement = 0f
        val out = FloatArray(MINUTES) { m ->
            val t = now.plusSeconds(m * 60L)
            val dwd = sampleTime(d, t) { g -> neighborhood(g, d.cy, d.cx) }
            if (motion == null || last == null) return@FloatArray dwd
            val ageMin = Duration.between(last.time, t).toMinutes().toFloat()
            // Zugbahn: Pixel pro 5 Minuten -> zurückverfolgen, wo der Regen jetzt herkommt
            val sy = d.cy - motion.first * ageMin / 5f
            val sx = d.cx - motion.second * ageMin / 5f
            // Kommt der Regen von außerhalb des Ausschnitts, weiß die eigene Hochrechnung nichts -> nur DWD
            if (sy < 0 || sx < 0 || sy > last.grid.size - 1 || sx > last.grid[0].size - 1) return@FloatArray dwd
            val own = at(last.grid, sy, sx)
            val w = 0.6f * exp(-ageMin / 25f)
            val v = w * own + (1 - w) * dwd
            if (m < 45) disagreement += kotlin.math.abs(levelOf(own, threshold) - levelOf(dwd, threshold))
            v
        }
        val firstEvent = out.indexOfFirst { it >= threshold }.let { if (it < 0) 60 else it }
        var conf = 96f - firstEvent * 0.22f - disagreement * 1.5f
        conf *= (0.75f + 0.25f * hitRate / 0.8f).coerceIn(0.7f, 1.05f)
        return out to conf.roundToInt().coerceIn(40, 98)
    }

    private fun levelOf(v: Float, thr: Float) = if (v >= thr) 1 else 0

    /** Wert zur Zeit t (Bright-Sky-Zeitstempel = Ende des 5-Min-Intervalls) linear interpoliert. */
    private fun sampleTime(d: RadarData, t: Instant, f: (Array<FloatArray>) -> Float): Float {
        val fr = d.frames
        if (fr.isEmpty()) return 0f
        val mid = { r: RadarFrame -> r.time.minusSeconds(150) }
        if (!t.isAfter(mid(fr.first()))) return f(fr.first().grid)
        for (i in 0 until fr.size - 1) {
            val a = mid(fr[i]); val b = mid(fr[i + 1])
            if (!t.isBefore(a) && !t.isAfter(b)) {
                val span = Duration.between(a, b).seconds.toFloat().coerceAtLeast(1f)
                val k = Duration.between(a, t).seconds / span
                return f(fr[i].grid) * (1 - k) + f(fr[i + 1].grid) * k
            }
        }
        return f(fr.last().grid)
    }

    private fun neighborhood(g: Array<FloatArray>, cy: Int, cx: Int): Float {
        var sum = 0f; var wsum = 0f
        for (dy in -1..1) for (dx in -1..1) {
            val y = cy + dy; val x = cx + dx
            if (y !in g.indices || x !in g[0].indices) continue
            val w = if (dy == 0 && dx == 0) 10f else if (dy == 0 || dx == 0) 1f else 0.5f
            sum += g[y][x] * w; wsum += w
        }
        return if (wsum == 0f) 0f else sum / wsum
    }

    /** Bilineares Sampling, außerhalb des Rasters = nächster Randwert. */
    private fun at(g: Array<FloatArray>, y: Float, x: Float): Float {
        if (g.isEmpty() || g[0].isEmpty()) return 0f
        val h = g.size; val w = g[0].size
        val yy = y.coerceIn(0f, (h - 1).toFloat()); val xx = x.coerceIn(0f, (w - 1).toFloat())
        val y0 = floor(yy).toInt(); val x0 = floor(xx).toInt()
        val y1 = min(y0 + 1, h - 1); val x1 = min(x0 + 1, w - 1)
        val fy = yy - y0; val fx = xx - x0
        val top = g[y0][x0] * (1 - fx) + g[y0][x1] * fx
        val bot = g[y1][x0] * (1 - fx) + g[y1][x1] * fx
        return top * (1 - fy) + bot * fy
    }

    /** Block-Matching: welche Verschiebung (dy, dx) macht a am ähnlichsten zu b? */
    internal fun estimateMotion(a: Array<FloatArray>, b: Array<FloatArray>): Pair<Float, Float>? {
        val h = min(a.size, b.size); if (h < 7) return null
        val w = min(a[0].size, b[0].size); if (w < 7) return null
        var total = 0f
        for (y in 0 until h) for (x in 0 until w) total += b[y][x]
        if (total < 0.5f) return null // kaum Regen im Ausschnitt -> keine verlässliche Bewegung
        // Bis 8 km in 5 Min (rund 100 km/h je Richtung), Winterschauer ziehen oft mit über 60 km/h
        val r = min(MAX_SHIFT, (min(h, w) - 1) / 4)
        var best = Float.MAX_VALUE; var by = 0; var bx = 0
        for (dy in -r..r) for (dx in -r..r) {
            var sse = 0f; var n = 0
            for (y in r until h - r) for (x in r until w - r) {
                val diff = b[y][x] - a[y - dy][x - dx]
                sse += diff * diff; n++
            }
            val score = sse / max(n, 1) + 0.0005f * (dy * dy + dx * dx) // leichte Bevorzugung kleiner Bewegungen
            if (score < best) { best = score; by = dy; bx = dx }
        }
        return by.toFloat() to bx.toFloat()
    }
}
