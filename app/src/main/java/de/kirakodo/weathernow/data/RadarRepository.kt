package de.kirakodo.weathernow.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

/** Ein Radarbild: Niederschlag in mm/h pro 1-km-Pixel. */
class RadarFrame(val time: Instant, val grid: Array<FloatArray>)

/** motion = Zugbahn (Zeilen, Spalten pro 5 Min), falls schon bekannt; sonst schätzt sie der Refiner. */
class RadarData(val frames: List<RadarFrame>, val cy: Int, val cx: Int, val motion: Pair<Float, Float>? = null)

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/**
 * Holt die DWD-Radardaten (Produkt RV, 5-Minuten-Schritte, 2 Std. Vorhersage, 1 km Raster)
 * über die freie Bright-Sky-API und berechnet daraus die Minuten-Vorhersage.
 * In Österreich und der Schweiz führen die dortigen amtlichen Quellen (siehe AlpineSources).
 */
object RadarRepository {
    private const val BASE = "https://api.brightsky.dev"

    suspend fun forecast(place: Place, prefs: Prefs): Forecast = withContext(Dispatchers.IO) {
        val now = Instant.now()
        val region = Region.of(place.lat, place.lon)
        var sunData: ExtraSources.Sun? = null
        // Alle Quellen gleichzeitig abfragen, damit die Ansage trotz mehr Quellen schnell bleibt
        val (radar, current, models, extra) = coroutineScope {
            val r = async { if (region == null) Base(loadRadar(place.lat, place.lon, now)) else loadAlpine(region, place, now) }
            // Bright Sky kennt nur Stationen bis 50 km Umkreis: in AT/CH wäre das eine deutsche Station hinter der Grenze
            val c = async { if (region != null) null else runCatching { loadCurrent(place.lat, place.lon) }.getOrNull() }
            val m = async { WeatherModels.load(place.lat, place.lon, now) }
            val w = async { ExtraSources.dwdWarning(place.lat, place.lon, now) }
            val e = async { ExtraSources.rainChance(place.lat, place.lon, now) }
            val n = async { ExtraSources.metNowcast(place.lat, place.lon, now) }
            val s = async { if (prefs.sunForecast) ExtraSources.sun(place.lat, place.lon, now) else null }
            Quad(r.await(), c.await(), m.await(), Triple(w.await(), e.await(), n.await())).also { sunData = s.await() }
        }
        val (warning, chance, metNow) = extra
        val geo = radar.geosphere
        // Ohne Radar und ohne Modelle gibt es nichts anzusagen -> wie "kein Internet" behandeln
        // Beide amtlichen Quellen weg, aber noch eine frische gespeicherte Ansage da: die ist besser als nur Modelle
        if (radar.data == null && geo == null) {
            val saved = prefs.loadForecast(place.id)
            if (models == null || saved != null && now.toEpochMilli() - saved.dataAtMillis < 30 * 60_000L) error("Keine Wetterdaten")
        }
        val temp = current?.optDouble("temperature")?.takeIf { !it.isNaN() } ?: geo?.temperature ?: models?.temperature
        val cond = current?.optString("condition") ?: ""
        // Schnee: Station meldet Schnee, sonst sagen die Modelle, ob es als Schnee fällt; erst zuletzt die Temperatur
        val snow = cond == "snow" || cond == "sleet" ||
            (geo?.snow ?: models?.snowShare?.let { it >= 0.5f } ?: (cond != "rain" && temp != null && temp <= 0.5)) ||
            (warning?.kind == "snow" && cond != "rain" && (temp == null || temp <= 2.0))

        val baseThr = if (prefs.ignoreDrizzle) RemoteConfig.drizzleThreshold else RemoteConfig.rainThreshold
        val result = if (radar.data == null) {
            // Kein Radar für diesen Ort: GeoSphere (Österreich), sonst nur die Modelle
            FloatArray(Refiner.MINUTES) { m -> geo?.minutes?.get(m)?.takeIf { !it.isNaN() } ?: models?.consensus()?.get(m) ?: 0f } to
                if (geo != null) 82 else 50
        } else if (prefs.aiRefine) {
            Refiner.refine(radar.data, now, baseThr * prefs.thresholdBias(place.id), prefs.hitRate(place.id))
        } else {
            Refiner.plain(radar.data, now) to 75
        }
        val thr = if (prefs.aiRefine) baseThr * prefs.thresholdBias(place.id) else baseThr
        val minutes = result.first
        var conf = result.second
        val sources = mutableListOf<String>()
        if (radar.data != null) sources += radar.name
        if (region != null && geo != null) {
            if (radar.data != null) for (i in minutes.indices) {
                val v = geo.minutes[i]
                if (v.isNaN()) continue
                val w = AlpineSources.geosphereWeight(region, radar.cover, i)
                minutes[i] = (1 - w) * minutes[i] + w * v
            }
            sources += "GeoSphere Austria"
        }
        // Zweite Radar-Hochrechnung (MET Norway, nur wo verfügbar): in der ersten Stunde dazumischen
        if (metNow != null && prefs.aiRefine) {
            for (i in minutes.indices) {
                val v = metNow[i]
                if (v.isNaN()) continue
                val w = if (i < 60) 0.35f else 0.35f * (1f - (i - 60) / 60f)
                minutes[i] = (1 - w) * minutes[i] + w * v
            }
            sources += "MET-Nowcast"
        }
        // Optional: stärkere KI-Vorhersage vom eigenen AMP-Server dazumischen (die App braucht ihn nicht).
        val server = if (prefs.aiRefine && radar.dwd) AmpClient.forecast(prefs, place.lat, place.lon) else null
        if (server != null) {
            val w = (0.35f + 0.4f * (server.confidence / 100f)).coerceIn(0.35f, 0.75f)
            for (i in minutes.indices) if (i < server.minutes.size) minutes[i] = (1 - w) * minutes[i] + w * server.minutes[i]
            conf = ((conf + server.confidence) / 2 + 5).coerceAtMost(98)
            sources += "AMP-Server"
        }
        val confirmed = current != null && stationConfirmsRain(current, now)
        // Zweite Meinung: Wettermodelle. Nahe Minuten zählt das Radar, weiter weg die Modelle mehr.
        if (models != null && prefs.aiRefine && (radar.data != null || geo != null)) {
            val cons = models.consensus()
            val radarWetHour = (0..60).any { minutes[it] >= thr }
            val modelsWet = models.wetCount(thr)
            // Radar sieht nur schwachen Niederschlag, kein Modell sieht etwas -> wahrscheinlich Fehlecho/Verdunstung,
            // außer eine Station in der Umgebung misst gerade selbst Regen
            if (modelsWet == 0 && !confirmed && radarWetHour && (0..60).maxOf { minutes[it] } < 1.0f) {
                for (i in 0..60) minutes[i] *= 0.5f
                conf = (conf - 8).coerceAtLeast(35)
            }
            for (i in minutes.indices) {
                val w = RemoteConfig.modelWeightStart + (RemoteConfig.modelWeightEnd + radar.extraModelWeight - RemoteConfig.modelWeightStart) * (i / 120f)
                minutes[i] = (1 - w) * minutes[i] + w * cons[i]
            }
            val agree = radarWetHour == (modelsWet * 2 >= models.perModel.size)
            conf = (conf + if (agree) 5 else -5).coerceIn(30, 97)
            sources += models.perModel.keys.joinToString(", ") { WeatherModels.MODELS[it] ?: it }
        }
        if (confirmed && !prefs.ignoreDrizzle) liftDrizzle(minutes, thr)
        // Abgleich mit der nächsten Wetterstation: misst sie gerade nichts, ist schwacher Radar-Niederschlag
        // oft nur in der Höhe (kommt nicht am Boden an) -> die nächsten Minuten als trocken werten.
        val stationPrecip = current?.optDouble("precipitation_10")?.takeIf { !it.isNaN() }
        val stationWet = cond in setOf("rain", "snow", "sleet", "hail") || (stationPrecip ?: 0.0) > 0.0
        // Nur wenn sie nah und aktuell ist: Schauer sind oft nur wenige km groß und ziehen schnell weiter.
        if (current != null && !stationWet && stationCounts(current, now) && minutes[0] >= thr && minutes[0] < 1.5f) {
            for (i in 0 until 10) if (minutes[i] < 1.5f) minutes[i] = 0f
            conf = (conf - 10).coerceAtLeast(40)
        }
        if (current != null) sources += "Wetterstation"
        if (radar.stationWet != null) {
            if (radar.stationWet == false && minutes[0] >= thr && minutes[0] < 1.5f) {
                for (i in 0 until 10) if (minutes[i] < 1.5f) minutes[i] = 0f
                conf = (conf - 10).coerceAtLeast(40)
            }
            sources += "MeteoSchweiz-Station"
        }
        // Ensemble (20 ICON-D2-Läufe) und DWD-Warnungen prüfen, ob die Ansage plausibel ist
        val wetSoon = (0..120).any { minutes[it] >= thr }
        if (chance != null) {
            conf += when {
                wetSoon && chance >= 0.5f -> 4
                wetSoon && chance < 0.15f -> -6
                !wetSoon && chance >= 0.6f -> -10 // trocken angesagt, aber viele Läufe sehen Schauer
                !wetSoon && chance < 0.1f -> 3
                else -> 0
            }
            sources += "ICON-D2-Ensemble"
        }
        if (warning != null) {
            conf += if (wetSoon) 3 else -8
            sources += "DWD-Warnungen"
        }
        conf = conf.coerceIn(30, 98)
        // Kurze Ausreißer (unter 4 Minuten) entfernen, die meist Radar-Rauschen sind
        removeBlips(minutes, thr, 4)
        val f = Forecast(
            placeId = place.id,
            createdAtMillis = now.toEpochMilli(),
            minutes = minutes,
            isSnow = snow,
            temperature = temp,
            confidence = conf,
            threshold = thr,
            sources = sources.joinToString(" + "),
            chance = chance?.let { (it * 100).toInt() } ?: -1,
            warning = warning?.title ?: "",
            sunState = sunData?.state ?: -1,
            sunAtMillis = sunData?.atMillis ?: 0L,
            station = current?.let { station(it, confirmed && !prefs.ignoreDrizzle) },
        )
        prefs.saveForecast(f)
        f
    }

    /** Grundlage der Ansage: ein Radar (DWD oder MeteoSchweiz) und in AT/CH zusätzlich der GeoSphere-Nowcast. */
    private class Base(
        val data: RadarData?,
        val name: String = "DWD-Radar",
        val dwd: Boolean = true,
        /** Wie gut das Radar den Ort sieht (0..1) */
        val cover: Float = 1f,
        val geosphere: AlpineSources.Nowcast? = null,
        val stationWet: Boolean? = null,
        /** Eigene Hochrechnung statt amtlicher Radar-Vorhersage: weiter hinten zählen die Modelle mehr */
        val extraModelWeight: Float = 0f,
    )

    private suspend fun loadAlpine(region: Region, place: Place, now: Instant): Base = coroutineScope {
        val lat = place.lat; val lon = place.lon
        val dwdCover = AlpineSources.dwdCover(lat, lon)
        val swissCover = AlpineSources.swissCover(lat, lon)
        // Schweiz: immer das Schweizer Radar. Österreich: das nähere Radar, im Osten keins (nur GeoSphere).
        val useSwiss = region == Region.CH || swissCover > dwdCover
        val geo = async { AlpineSources.geosphere(lat, lon, now) }
        val station = async { if (region == Region.CH) AlpineSources.swissStationWet(lat, lon, now) else null }
        val swiss = async { if (useSwiss) AlpineSources.swissRadar(lat, lon, now) else null }
        val s = swiss.await()
        if (s != null) return@coroutineScope Base(
            s, "MeteoSchweiz-Radar", false, swissCover, geo.await(), station.await(), extraModelWeight = 0.15f,
        )
        // Ersatz: DWD-Radar, aber nur wo es wirklich hinreicht (sonst meldet es fälschlich "trocken")
        val d = if (dwdCover >= 0.3f) runCatching { loadRadar(lat, lon, now) }.getOrNull()?.takeIf { it.frames.isNotEmpty() } else null
        Base(d, dwd = d != null, cover = dwdCover, geosphere = geo.await(), stationWet = station.await())
    }

    private fun removeBlips(m: FloatArray, thr: Float, minLen: Int) {
        var i = 0
        while (i < m.size) {
            if (m[i] >= thr) {
                var j = i
                while (j < m.size && m[j] >= thr) j++
                if (j - i < minLen && j < m.size && i > 0) for (k in i until j) m[k] = 0f
                i = j
            } else i++
        }
    }

    private fun loadRadar(lat: Double, lon: Double, now: Instant): RadarData {
        val start = now.minus(35, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val end = now.plus(125, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val url = "$BASE/radar?lat=$lat&lon=$lon&distance=30000&format=plain" +
            "&date=${enc(start.toString())}&last_date=${enc(end.toString())}"
        val json = JSONObject(get(url))
        val arr = json.getJSONArray("radar")
        val frames = ArrayList<RadarFrame>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val t = OffsetDateTime.parse(o.getString("timestamp")).toInstant()
            val rows = o.getJSONArray("precipitation_5")
            val grid = Array(rows.length()) { r ->
                val row = rows.getJSONArray(r)
                // Wert = 0,01 mm pro 5 Minuten -> mm/h = v * 0,01 * 12
                FloatArray(row.length()) { c -> row.optInt(c, 0) * 0.12f }
            }
            frames.add(RadarFrame(t, grid))
        }
        frames.sortBy { it.time }
        val h = frames.firstOrNull()?.grid?.size ?: 1
        val w = frames.firstOrNull()?.grid?.firstOrNull()?.size ?: 1
        var cy = h / 2
        var cx = w / 2
        json.optJSONObject("latlon_position")?.let { p ->
            val x = p.optDouble("x", Double.NaN)
            val y = p.optDouble("y", Double.NaN)
            if (!x.isNaN() && !y.isNaN() && x.toInt() in 0 until w && y.toInt() in 0 until h) {
                cx = x.toInt(); cy = y.toInt()
            }
        }
        return RadarData(frames, cy, cx)
    }

    private fun loadCurrent(lat: Double, lon: Double): JSONObject =
        parseCurrent(get("$BASE/current_weather?lat=$lat&lon=$lon"))

    /** Messwerte plus "rain_distance": Entfernung (m) der Station, die den Niederschlag misst. */
    internal fun parseCurrent(text: String): JSONObject {
        val j = JSONObject(text)
        val w = j.getJSONObject("weather")
        // Fehlt der Station ein Wert, nimmt Bright Sky ihn von einer weiter entfernten (fallback_source_ids)
        val main = w.optInt("source_id", -1)
        val id = w.optJSONObject("fallback_source_ids")?.optInt("precipitation_10", main) ?: main
        val condId = w.optJSONObject("fallback_source_ids")?.optInt("condition", main) ?: main
        val src = j.optJSONArray("sources")
        for (i in 0 until (src?.length() ?: 0)) {
            val s = src!!.getJSONObject(i)
            if (s.optInt("id", -2) == condId && !s.isNull("distance")) w.put("cond_distance", s.getDouble("distance"))
            if (s.optInt("id", -2) != id) continue
            if (!s.isNull("distance")) w.put("rain_distance", s.getDouble("distance"))
            if (!s.isNull("lat") && !s.isNull("lon")) w.put("rain_lat", s.getDouble("lat")).put("rain_lon", s.getDouble("lon")).put("rain_station", s.optString("station_name"))
        }
        return w
    }

    /** Die messende Station für die Karte, wenn sie Ort, Messwert und Zeit liefert. */
    internal fun station(w: JSONObject, confirms: Boolean): Station? {
        val mm = w.optDouble("precipitation_10").takeIf { !it.isNaN() } ?: return null
        val at = runCatching { OffsetDateTime.parse(w.getString("timestamp")).toInstant() }.getOrNull() ?: return null
        if (w.isNull("rain_lat")) return null
        val name = w.optString("rain_station").lowercase().split(' ', '-').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        return Station(name, w.getDouble("rain_lat"), w.getDouble("rain_lon"), mm.toFloat(), at.toEpochMilli(), confirms)
    }

    /** Bestätigt eine Station den Radar-Regen? Höchstens 20 km entfernt und 45 Min alt (Bright Sky hinkt oft 30 Min nach). */
    internal fun stationConfirmsRain(w: JSONObject, now: Instant): Boolean {
        val at = runCatching { OffsetDateTime.parse(w.getString("timestamp")).toInstant() }.getOrNull() ?: return false
        if (at.isBefore(now.minusSeconds(45 * 60L))) return false
        val gauge = w.optDouble("precipitation_10", 0.0).let { !it.isNaN() && it > 0.0 } &&
            w.optDouble("rain_distance", Double.MAX_VALUE) <= 20_000.0
        // Der Regenmesser zählt erst ab 0,1 mm in 10 Min (0,6 mm/h): bei Niesel steht dort 0, während der
        // Wettersensor der Station schon Regen meldet
        val sensor = w.optString("condition") in WET && w.optDouble("cond_distance", Double.MAX_VALUE) <= 20_000.0
        return gauge || sensor
    }

    /**
     * Das Radar unterschätzt Niesel: die Werte liegen dann knapp um die Schwelle (0,12 bis 0,36 mm/h), obwohl es
     * regnet. Misst eine Station in der Umgebung Regen, zählt das zusammenhängende Radar-Echo ab jetzt als Regen
     * (höchstens 30 Min voraus, danach gilt wieder allein die Vorhersage).
     */
    internal fun liftDrizzle(minutes: FloatArray, thr: Float) {
        var i = 0
        while (i < 30 && i < minutes.size && minutes[i] >= ECHO) { if (minutes[i] < thr) minutes[i] = thr; i++ }
    }
    private const val ECHO = 0.1f
    private val WET = setOf("rain", "snow", "sleet", "hail")

    /** Darf die Station schwachen Radar-Regen auf "trocken" setzen? Höchstens 5 km entfernt und 20 Min alt. */
    internal fun stationCounts(w: JSONObject, now: Instant): Boolean {
        if (w.isNull("precipitation_10")) return false
        val at = runCatching { OffsetDateTime.parse(w.getString("timestamp")).toInstant() }.getOrNull() ?: return false
        return w.optDouble("rain_distance", Double.MAX_VALUE) <= 5000.0 && !at.isBefore(now.minusSeconds(20 * 60L))
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun cachedGet(url: String, ttlMs: Long): String = Http.cachedText(url, ttlMs)
    fun get(url: String): String = Http.text(url)
}
