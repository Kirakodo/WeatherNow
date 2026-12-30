package de.kirakodo.weathernow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.tan

class RadarAccuracyTest {
    private fun mercY(lat: Double) = ln(tan(PI / 4 + lat * PI / 360)) * 180 / PI

    /** Wo zeichnet die Karte den Ort? Innerhalb eines Feldes wird das Bild gleichmäßig verteilt. */
    @Test fun kartenLage() {
        val n = RadarMapRepository.MESH
        for ((lat, lon) in listOf(52.24 to 12.97, 48.14 to 11.58, 50.94 to 6.96, 53.55 to 10.0)) {
            val (r, c) = RadolanGrid.toPixel(lat, lon)
            // Ort liegt mitten in einem Feld (ungünstigster Fall), nicht auf einem Stützpunkt
            val top = r.roundToInt() - 244; val left = c.roundToInt() - 244
            val mesh = RadolanGrid.mesh(top, left, top + 460, left + 460, n)
            val fy = (r - top) / 461 * n; val fx = (c - left) / 461 * n
            val y = floor(fy).toInt(); val x = floor(fx).toInt()
            fun mix(f: (Pair<Double, Double>) -> Double): Double {
                fun at(yy: Int, xx: Int) = f(mesh[yy * (n + 1) + xx])
                val a = at(y, x) * (1 - (fx - x)) + at(y, x + 1) * (fx - x)
                val b = at(y + 1, x) * (1 - (fx - x)) + at(y + 1, x + 1) * (fx - x)
                return a * (1 - (fy - y)) + b * (fy - y)
            }
            val k = 111.2 * cos(lat * PI / 180)
            val err = hypot((mix { it.second } - lon) * k, (mix { mercY(it.first) } - mercY(lat)) * k)
            assertTrue("$lat,$lon: $err km", err < 0.3)
        }
    }

    @Test fun schnelleZugbahn() {
        fun frame(y0: Int, x0: Int) = Array(61) { y -> FloatArray(61) { x -> (4f - hypot((y - y0).toFloat(), (x - x0).toFloat())).coerceAtLeast(0f) } }
        assertEquals(2f to 5f, Refiner.estimateMotion(frame(28, 25), frame(30, 30))) // 65 km/h
        assertEquals(-7f to -3f, Refiner.estimateMotion(frame(33, 32), frame(26, 29)))
        assertEquals(0f to 0f, Refiner.estimateMotion(frame(30, 30), frame(30, 30)))
    }

    private fun current(distance: Int, time: String, fallback: String = "") = RadarRepository.parseCurrent(
        """{"weather":{"source_id":1,"timestamp":"$time","condition":"dry","precipitation_10":0.0$fallback},
        "sources":[{"id":1,"distance":$distance},{"id":2,"distance":16935}]}""",
    )

    @Test fun stationBestaetigtRegen() {
        val now = Instant.parse("2026-12-30T21:05:00Z")
        fun st(mm: String, km: Int, time: String, cond: String = "dry", far: String = "") = RadarRepository.parseCurrent(
            """{"weather":{"source_id":1,"timestamp":"$time","condition":"$cond","precipitation_10":$mm$far},
            "sources":[{"id":1,"distance":${km * 1000}},{"id":2,"distance":40000}]}""",
        )
        // 30.12. 23:00 UTC: Regenmesser 0,0, Wettersensor meldet Regen, Radar 0,12 mm/h
        assertTrue("Sensor meldet Niesel", RadarRepository.stationConfirmsRain(st("0.0", 5, "2026-12-30T20:30:00+00:00", "rain"), now))
        assertFalse("Sensor von ferner Station", RadarRepository.stationConfirmsRain(st("0.0", 5, "2026-12-30T20:30:00+00:00", "rain", ",\"fallback_source_ids\":{\"condition\":2}"), now))
        assertFalse("Sensor zu alt", RadarRepository.stationConfirmsRain(st("0.0", 5, "2026-12-30T20:00:00+00:00", "rain"), now))
        assertTrue(RadarRepository.stationConfirmsRain(st("0.1", 5, "2026-12-30T20:30:00+00:00"), now))
        assertFalse("misst nichts", RadarRepository.stationConfirmsRain(st("0.0", 5, "2026-12-30T20:30:00+00:00"), now))
        assertFalse("kein Wert", RadarRepository.stationConfirmsRain(st("null", 5, "2026-12-30T20:30:00+00:00"), now))
        assertFalse("zu weit", RadarRepository.stationConfirmsRain(st("0.1", 25, "2026-12-30T20:30:00+00:00"), now))
        assertFalse("zu alt", RadarRepository.stationConfirmsRain(st("0.1", 5, "2026-12-30T20:00:00+00:00"), now))
    }

    @Test fun nieselMitStationZaehltAlsRegen() {
        // Werte wie am 30.12. abends: Echo knapp um die Schwelle, Schwelle durch Lernen erhöht
        val m = FloatArray(121) { if (it < 25) 0.26f else if (it < 55) 0.12f else 0f }
        RadarRepository.liftDrizzle(m, 0.3f)
        assertTrue((0 until 30).all { m[it] >= 0.3f })
        assertEquals(0.12f, m[30], 0f)
        val dry = FloatArray(121) { if (it < 5) 0.05f else 0.4f }
        RadarRepository.liftDrizzle(dry, 0.3f)
        assertEquals("ohne Echo bleibt es trocken", 0.05f, dry[0], 0f)
    }

    @Test fun stationNurNahUndAktuell() {
        val now = Instant.parse("2026-12-28T08:05:00Z")
        assertTrue(RadarRepository.stationCounts(current(3000, "2026-12-28T07:50:00+00:00"), now))
        assertFalse("zu weit", RadarRepository.stationCounts(current(15766, "2026-12-28T07:50:00+00:00"), now))
        assertFalse("zu alt", RadarRepository.stationCounts(current(3000, "2026-12-28T07:30:00+00:00"), now))
        assertFalse("Wert von ferner Station", RadarRepository.stationCounts(current(3000, "2026-12-28T07:50:00+00:00", ",\"fallback_source_ids\":{\"precipitation_10\":2}"), now))
    }
}
