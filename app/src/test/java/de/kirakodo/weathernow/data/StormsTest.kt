package de.kirakodo.weathernow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class StormsTest {
    // echte Zeilen des DWD (Gewittercluster) vom 28.12.2026, dazu eine ältere und eine leere
    private fun row(onset: String, rest: String, geo: String) =
        """{"type":"Feature","geometry":$geo,"properties":{"ID":"26127947001","ONSET":"$onset",$rest}}"""
    private val empty = """"II":null,"SSPEED":null,"SDIR":null,"HIST":null"""
    private val real = """"II":31,"SSPEED":69.7,"SDIR":299,"HIST":{"type":"LineString","coordinates":[[11.0363,53.1902],[10.9647,53.217]]}"""
    private val point = """{"type":"Point","coordinates":[11.0363,53.1902]}"""
    private fun json(vararg r: String) = """{"features":[${r.joinToString(",")}]}"""
    private val now = Instant.parse("2026-12-28T14:20:00Z")

    @Test fun echteZeile() {
        val d = Storms.parse(json(row("2026-12-28T14:10:00Z", real, point), row("2026-12-28T14:15:00Z", real, point)), now)
        assertEquals("nur der neueste Lauf", 1, d.cells.size)
        val c = d.cells[0]
        assertEquals(53.1902, c.lat, 0.0); assertEquals(11.0363, c.lon, 0.0)
        assertEquals("kommt aus 299°, zieht nach 119°", 119.0, c.heading, 0.0)
        // Zugrichtung passt zur bisherigen Bahn (neueste Position zuerst)
        val (old, new) = c.track[1] to c.track[0]
        assertEquals(c.heading, Geo.bearing(old.first, old.second, new.first, new.second), 5.0)
        assertEquals("Südosten", Geo.towards(c.heading))
    }

    @Test fun leerIstNichtVeraltet() {
        assertTrue(Storms.parse(json(row("2026-12-28T14:10:00Z", real, point), row("2026-12-28T14:15:00Z", empty, "null")), now).cells.isEmpty())
        assertTrue(runCatching { Storms.parse(json(), now) }.isFailure)
        assertTrue(runCatching { Storms.parse(json(row("2026-12-28T13:40:00Z", real, point)), now) }.isFailure)
    }

    private fun cell(lat: Double, lon: Double, speed: Double, heading: Double, level: Int = 1) = StormCell("x", lat, lon, speed, heading, level, emptyList(), 0L)

    @Test fun naehert() {
        // 60 km westlich von Berlin, zieht mit 60 km/h nach Osten: in etwa 1 Std. da
        val (la, lo) = Geo.move(52.52, 13.405, 270.0, 60.0)
        val a = Storms.approach(cell(la, lo, 60.0, 90.0), 52.52, 13.405, 0L)
        assertEquals(60.0, a.km, 0.1); assertEquals("westlich", Geo.where(a.dir))
        assertEquals(60.0, a.inMin.toDouble(), 1.0); assertTrue(a.closestKm < 2); assertTrue(a.hits)
        // eine halbe Stunde später ist es halb so weit weg
        assertEquals(30.0, Storms.approach(a.cell, 52.52, 13.405, 1_800_000L).km, 0.5)
        // zieht weg
        val b = Storms.approach(cell(la, lo, 60.0, 270.0), 52.52, 13.405, 0L)
        assertEquals(0, b.inMin); assertFalse(b.hits)
    }

    @Test fun zielLiegtNebenDerZugbahn() {
        val (la, lo) = Geo.move(52.52, 13.405, 270.0, 60.0)
        val c = cell(la, lo, 40.0, 0.0)
        val t = Storms.target(c, 52.52, 13.405, 0L)!!
        val (cLat, cLon) = c.at(t.driveMin * 60_000L)
        assertEquals(Storms.SAFE_KM, Geo.km(t.lat, t.lon, cLat, cLon), 0.1)
        assertTrue("auf der Seite des Fahrers", t.lon > cLon)
        assertTrue("rechtzeitig dort", Geo.km(52.52, 13.405, t.lat, t.lon) * 1.3 / 70 * 60 <= t.driveMin)
        assertNull("zu weit", Storms.target(c, 48.14, 11.58, 0L))
        assertNotNull("steht", Storms.target(cell(la, lo, 0.0, 0.0), 52.52, 13.405, 0L))
    }

    @Test fun stufen() = assertEquals(listOf(1, 2, 2, 3, 3, 4), listOf(31, 33, 38, 40, 49, 95).map { Storms.level(it) })

    @Test fun meldungNurBeiSteigerung() {
        val (la, lo) = Geo.move(52.52, 13.405, 270.0, 40.0)
        fun stage(heading: Double, level: Int) = de.kirakodo.weathernow.work.stormStage(Storms.approach(cell(la, lo, 60.0, heading, level), 52.52, 13.405, 0L))
        assertEquals(listOf(1, 2, 3, 4), listOf(stage(270.0, 1), stage(90.0, 1), stage(270.0, 3), stage(90.0, 3)))
    }

    @Test fun warnungen() {
        fun w(onset: String, expires: String) = """{"geometry":{"type":"MultiPolygon","coordinates":[[[[10.0,51.0],[11.0,51.0],[11.0,52.0],[10.0,51.0]]]]},
            "properties":{"EVENT":"SCHWERES GEWITTER","SEVERITY":"Severe","ONSET":"$onset","EXPIRES":"$expires"}}"""
        val l = Storms.parseWarnings(json(
            w("2026-12-28T14:00:00Z", "2026-12-28T15:00:00Z"), w("2026-12-28T12:00:00Z", "2026-12-28T14:00:00Z"), w("2026-12-28T20:00:00Z", "2026-12-28T22:00:00Z"),
        ), now)
        assertEquals(1, l.size); assertEquals(3, l[0].level); assertEquals(51.0 to 10.0, l[0].rings[0][0])
    }

    @Test fun blitzbildEcken() {
        val (lat, lon) = Storms.lightningCorners[2]
        assertEquals(17.0, lon, 0.01); assertEquals(45.5, lat, 0.3)
    }

    @Test fun kartenausschnitt() {
        val pts = listOf(52.52 to 13.405, 52.35 to 12.8, 52.44 to 13.13)
        val (z, lat, lon) = de.kirakodo.weathernow.ui.fitMap(pts, 1080f, 2000f, 300f, 1000f)!!
        fun y(la: Double) = Math.log(Math.tan(Math.PI / 4 + la * Math.PI / 360)) / (2 * Math.PI)
        val world = 256 * Math.pow(2.0, z)
        pts.forEach { (la, lo) ->
            assertTrue("$la", 1000 - (y(la) - y(lat)) * world in 300.0..1000.0)
            assertTrue("$lo", 540 + (lo - lon) / 360 * world in 0.0..1080.0)
        }
    }
}
