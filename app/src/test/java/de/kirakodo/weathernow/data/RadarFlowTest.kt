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

    @Test fun stationFuerDieKarte() {
        val w = RadarRepository.parseCurrent(
            """{"weather":{"source_id":7,"timestamp":"2026-12-30T22:00:00+00:00","condition":"rain","precipitation_10":0.1},
            "sources":[{"id":7,"lat":52.3813,"lon":13.0622,"station_name":"POTSDAM","distance":4329}]}""",
        )
        val s = RadarRepository.station(w, true)!!
        assertEquals("Potsdam", s.name); assertEquals(52.3813, s.lat, 1e-6); assertEquals(0.1f, s.mm10, 1e-6f); assertTrue(s.confirms)
        assertEquals(java.time.Instant.parse("2026-12-30T22:00:00Z").toEpochMilli(), s.atMillis)
        // übersteht das Speichern der Vorhersage
        val f = Forecast("x", 1000L, FloatArray(121), false, null, 80, 0.2f, station = s)
        assertEquals(s, Forecast.fromJson(org.json.JSONObject(f.toJson().toString())).station)
        assertEquals(null, Forecast.fromJson(org.json.JSONObject(f.copy(station = null).toJson().toString())).station)
        assertEquals(null, RadarRepository.station(org.json.JSONObject("""{"timestamp":"2026-12-30T22:00:00+00:00","precipitation_10":0.1}"""), false))
    }

    @Test fun nieselAufDerKarteNurAmOrt() {
        val mm = FloatArray(100 * 100) { -0.12f } // überall schwaches Echo
        RadarMapRepository.liftDrizzle(mm, 100, 100, 50, 50)
        assertEquals(0.2f, mm[50 * 100 + 50], 0f); assertEquals(0.2f, mm[50 * 100 + 74], 0f)
        assertEquals(-0.12f, mm[50 * 100 + 80], 0f); assertEquals(-0.12f, mm[20 * 100 + 20], 0f)
    }

    @Test fun leisteZeigtDieMeldung() {
        val t = java.time.Instant.parse("2026-12-30T22:00:00Z")
        val frames = List(4) { MapFrame(t.plusSeconds(300L * (it - 2)), ByteArray(0), 0.9f) } // 21:50 .. 22:05
        val f = Forecast("x", t.toEpochMilli(), FloatArray(121) { if (it < 4) 0.25f else 0f }, false, null, 80, 0.2f)
        val v = de.kirakodo.weathernow.ui.timelineValues(frames, f)
        assertEquals(listOf(0.9f, 0.9f, 0.25f, 0.25f), v) // vor der Meldung Radar, danach die Meldung
        assertEquals(listOf(0.9f, 0.9f, 0.9f, 0.9f), de.kirakodo.weathernow.ui.timelineValues(frames, null))
    }
}
