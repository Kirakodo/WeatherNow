package de.kirakodo.weathernow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.exp

class AlpineSourcesTest {
    private val now = Instant.parse("2026-12-23T18:33:00Z")

    @Test fun regionen() {
        val at = listOf(48.21 to 16.37, 47.07 to 15.44, 47.80 to 13.04, 47.27 to 11.39, 47.50 to 9.75, 46.62 to 14.31, 48.30 to 14.29)
        val ch = listOf(47.37 to 8.54, 46.20 to 6.14, 46.00 to 8.95, 47.55 to 7.59, 47.14 to 9.52, 47.70 to 8.63, 46.50 to 9.84)
        val other = listOf(52.52 to 13.40, 47.55 to 9.69, 47.84 to 12.98, 47.67 to 9.17, 47.61 to 7.66, 45.46 to 9.19, 48.15 to 17.11, 48.14 to 11.58)
        at.forEach { assertEquals("$it", Region.AT, Region.of(it.first, it.second)) }
        ch.forEach { assertEquals("$it", Region.CH, Region.of(it.first, it.second)) }
        other.forEach { assertNull("$it", Region.of(it.first, it.second)) }
    }

    private fun geo(rr: String, pt: String) = """{"timestamps":["2026-12-23T18:30+00:00","2026-12-23T18:45+00:00","2026-12-23T19:00+00:00","2026-12-23T19:15+00:00","2026-12-23T19:30+00:00"],
        "features":[{"properties":{"parameters":{"rr":{"data":[$rr]},"pt":{"data":[$pt]},"t2m":{"data":[1,2,3,4,5]}}}}]}"""

    @Test fun geosphere() {
        val n = AlpineSources.parseGeosphere(geo("0,0,0.5,0.5,0", "255,255,5,5,255"), now)!!
        assertEquals(true, n.snow)
        assertEquals(2.0, n.temperature!!, 0.0)
        assertEquals(0f, n.minutes[0], 0f)
        // 0,5 mm in 15 Min = 2 mm/h, Mitte des Abschnitts 18:45–19:00 liegt bei Minute 19/20
        assertEquals(2f, n.minutes[20], 0.01f)
        assertTrue(n.minutes.indexOfFirst { it >= 0.2f } in 5..12)
        assertTrue(n.minutes[58].isNaN())
        // veraltet -> Quelle weglassen
        assertNull(AlpineSources.parseGeosphere(geo("0,0,0,0,0", "255,255,255,255,255"), Instant.parse("2026-12-23T20:00:00Z")))
        assertNull(AlpineSources.parseGeosphere(geo("0,null,0,0,0", "255,255,255,255,255"), now))
    }

    @Test fun echtesRadarbild() {
        val bytes = javaClass.getResourceAsStream("/meteoschweiz-rzc-20261223-1830.h5")!!.readBytes()
        val f = AlpineSources.decode(bytes, now)
        // Vergleichswerte mit h5py ermittelt
        assertEquals(101604, f.v.count { it.isNaN() })
        assertEquals(2.9600f, f.v[569 * 710 + 584], 0.001f)
        // Ecken laut Datei
        val (r0, c0) = AlpineSources.toPixel(49.3744010925293, 2.689419984817505)
        val (r1, c1) = AlpineSources.toPixel(43.61899948120117, 11.955599784851074)
        assertEquals(0.0, r0, 0.05); assertEquals(0.0, c0, 0.05)
        assertEquals(640.0, r1, 0.05); assertEquals(710.0, c1, 0.05)
        assertNotNull(AlpineSources.project(f, null, 47.37, 8.54))
        assertNull("Wien liegt außerhalb", AlpineSources.project(f, null, 48.21, 16.37))
    }

    private fun cell(t: Instant, cy: Double, cx: Double) = AlpineSources.SwissFrame(t, 640, 710, FloatArray(640 * 710) {
        val y = it / 710 - cy; val x = it % 710 - cx
        (6 * exp(-(y * y + x * x) / 60)).toFloat().let { v -> if (v < 0.05f) 0f else v }
    })

    @Test fun zugbahnKommtAnUndZiehtWeiter() {
        val (r, c) = AlpineSources.toPixel(47.0, 8.0)
        val t = Instant.parse("2026-12-23T18:30:00Z")
        // Schauer 24 km westlich, zieht 4 km je 5 Min nach Osten -> Kern in 30 Min da
        val a = cell(t.minusSeconds(600), r, c - 32); val b = cell(t, r, c - 24)
        val m = AlpineSources.motion(a, b, r.toInt(), c.toInt())!!
        assertEquals(0f, m.first, 0.2f); assertEquals(4f, m.second, 0.2f)
        val d = AlpineSources.project(b, a, 47.0, 8.0)!!
        val out = Refiner.refine(d, t, 0.2f, 0.8f).first
        assertTrue(out[0] < 0.2f)
        val start = out.indexOfFirst { it >= 0.2f }
        val end = (start until out.size).first { out[it] < 0.2f }
        assertTrue("Beginn $start", start in 8..22)
        assertTrue("Ende $end", end in 38..56)
        assertTrue(abs(out.indices.maxBy { out[it] } - 30) <= 6)
    }

    @Test fun station() {
        val head = "station_abbr;reference_timestamp;tre200s0;rre150z0\n"
        assertEquals(0.3, AlpineSources.parseStation(head + "SMA;23.12.2026 18:10;1;0\nSMA;23.12.2026 18:20;1;0.3\nSMA;23.12.2026 18:30;1;\n", now)!!, 0.0)
        assertNull(AlpineSources.parseStation(head + "SMA;23.12.2026 12:00;1;0.3\n", now))
        assertNull(AlpineSources.parseStation("station_abbr;reference_timestamp;tre200s0\nX;23.12.2026 18:30;1\n", now))
    }

    @Test fun gewichte() {
        // Wien: kein Radar, nur GeoSphere
        assertEquals(0f, AlpineSources.dwdCover(48.21, 16.37), 0f)
        assertEquals(1f, AlpineSources.geosphereWeight(Region.AT, 0f, 0), 0f)
        assertTrue(AlpineSources.geosphereWeight(Region.CH, 1f, 0) < 0.2f)
        assertFalse(AlpineSources.swissCover(46.2, 6.14) < 1f)
    }
}
