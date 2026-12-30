package de.kirakodo.weathernow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class RadarFlowTest {
    private val w = 200; private val h = 180

    /** Zwei Regenfelder, um (dx, dy) verschoben. */
    private fun rain(dx: Float, dy: Float) = ByteArray(w * h) { i ->
        val x = i % w - dx; val y = i / w - dy
        fun blob(cx: Float, cy: Float, r: Float, mm: Float) = mm * exp(-((x - cx) * (x - cx) + (y - cy) * (y - cy)) / (r * r))
        RadarColors.level(blob(60f, 70f, 22f, 4f) + blob(140f, 110f, 30f, 1.5f)).toByte()
    }

    @Test fun zugbahnWirdErkannt() {
        val n = RadarMapRepository.MESH
        val flow = RadarFlow.estimate(rain(0f, 0f), rain(7f, -3f), w, h, n)
        assertEquals((n + 1) * (n + 1) * 2, flow.size)
        for (i in flow.indices step 2) {
            assertEquals("dx bei ${i / 2}", 7f, flow[i], 1.2f)
            assertEquals("dy bei ${i / 2}", -3f, flow[i + 1], 1.2f)
        }
    }

    @Test fun ohneRegenKeineBewegung() {
        val leer = ByteArray(w * h)
        assertTrue(RadarFlow.estimate(leer, leer, w, h, 16).all { it == 0f })
    }

    @Test fun stufenUndZeit() {
        for (mm in listOf(0.2f, 1f, 8f, 40f)) assertEquals(mm, RadarColors.mmh(RadarColors.level(mm)), mm * .03f)
        assertEquals(0, RadarColors.level(0.05f))
        assertEquals(0, RadarColors.table(classic = false, lightMap = false)[0])
        val t = java.time.Instant.parse("2026-12-30T21:00:00Z")
        val a = RadarArea(List(3) { MapFrame(t.plusSeconds(300L * it), ByteArray(0), null) }, 0, 0, emptyList(), emptyList())
        val (i, f) = a.at(t.epochSecond + 450.0)
        assertEquals(1, i); assertEquals(.5f, f, 1e-4f)
        assertEquals(1 to 1f, a.at(t.epochSecond + 9999.0))
        assertEquals(0 to 0f, a.at(t.epochSecond - 50.0))
    }
}
