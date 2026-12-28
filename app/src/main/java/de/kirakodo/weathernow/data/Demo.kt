package de.kirakodo.weathernow.data

import java.time.Instant

/** NUR VORSCHAU-ZWEIG: Beispiel-Gewitter um Berlin im Format des DWD. Nie nach main übernehmen. */
object Demo {
    private class S(val dir: Double, val km: Double, val head: Double, val v: Double, val code: Int)
    private val storms = listOf(S(245.0, 45.0, 66.0, 48.0, 40), S(330.0, 62.0, 80.0, 40.0, 31), S(165.0, 58.0, 50.0, 52.0, 33))
    private fun pos(s: S) = Geo.move(52.52, 13.405, s.dir, s.km)

    fun cells(now: Instant): String {
        val t = Instant.ofEpochSecond(now.epochSecond / 300 * 300 - 300)
        return storms.mapIndexed { i, s ->
            val (la, lo) = pos(s)
            val hist = (0..5).joinToString(",") { k -> Geo.move(la, lo, s.head + 180 + k * 2, s.v / 12 * k).let { "[${it.second},${it.first}]" } }
            """{"geometry":{"type":"Point","coordinates":[$lo,$la]},"properties":{"ID":"demo$i","ONSET":"$t","II":${s.code},"SSPEED":${s.v},"SDIR":${(s.head + 180) % 360},"HIST":{"type":"LineString","coordinates":[$hist]}}}"""
        }.joinToString(",", """{"features":[""", "]}")
    }

    fun warnings(now: Instant): String {
        val (la, lo) = pos(storms[0])
        val ring = (0..14).joinToString(",") { k -> Geo.move(la, lo, k % 14 * 360.0 / 14, 17.0 + (k % 14 * 7 % 5) * 2.5).let { "[${it.second},${it.first}]" } }
        return """{"features":[{"geometry":{"type":"MultiPolygon","coordinates":[[[$ring]]]},"properties":{"EVENT":"SCHWERES GEWITTER","SEVERITY":"Severe","ONSET":"${now.minusSeconds(600)}","EXPIRES":"${now.plusSeconds(3600)}"}}]}"""
    }

    /** Blitzdichte wie im DWD-Bild (1-km-nahe Kästchen, DWD-Farben). */
    fun lightning(): ByteArray {
        val b = android.graphics.Bitmap.createBitmap(780, 900, android.graphics.Bitmap.Config.ARGB_8888)
        val rnd = java.util.Random(4)
        val cols = listOf("#FFFFBE", "#FAFF5A", "#A0D71E", "#46BE7D", "#00D7E1")
        for (s in storms) {
            val (la, lo) = pos(s)
            val mx = lo * Math.PI / 180 * 6378137; val my = Math.log(Math.tan(Math.PI / 4 + la * Math.PI / 360)) * 6378137
            val px = ((mx - 334111) / (1892431 - 334111) * 780).toInt(); val py = ((7500000 - my) / 1800000 * 900).toInt()
            val r = if (s.code >= 40) 6 else 4
            for (y in -r..r) for (x in -r..r) {
                val d = Math.hypot(x.toDouble(), y.toDouble()) / r + rnd.nextDouble() * .5
                if (d < 1.05) b.setPixel(px + x, py + y, android.graphics.Color.parseColor(cols[((1.05 - d) * (if (s.code >= 40) 5 else 3)).toInt().coerceIn(0, 4)]))
            }
        }
        return java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
