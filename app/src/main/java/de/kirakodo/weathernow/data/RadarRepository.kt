package de.kirakodo.weathernow.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

/** Ein Radarbild: Niederschlag in mm/h pro 1-km-Pixel. */
class RadarFrame(val time: Instant, val grid: Array<FloatArray>)

class RadarData(val frames: List<RadarFrame>, val cy: Int, val cx: Int)

/**
 * Holt die DWD-Radardaten (Produkt RV, 5-Minuten-Schritte, 2 Std. Vorhersage, 1 km Raster)
 * über die freie Bright-Sky-API und berechnet daraus die Minuten-Vorhersage.
 */
object RadarRepository {
    private const val BASE = "https://api.brightsky.dev"

    suspend fun forecast(place: Place, prefs: Prefs): Forecast = withContext(Dispatchers.IO) {
        val now = Instant.now()
        val radar = loadRadar(place.lat, place.lon, now)
        val current = runCatching { loadCurrent(place.lat, place.lon) }.getOrNull()
        val temp = current?.optDouble("temperature")?.takeIf { !it.isNaN() }
        val cond = current?.optString("condition") ?: ""
        val snow = cond == "snow" || cond == "sleet" || (temp != null && temp <= 1.0)

        val baseThr = if (prefs.ignoreDrizzle) 0.5f else 0.1f
        val result = if (prefs.aiRefine) {
            Refiner.refine(radar, now, baseThr * prefs.thresholdBias(place.id), prefs.hitRate(place.id))
        } else {
            Refiner.plain(radar, now) to 75
        }
        val f = Forecast(
            placeId = place.id,
            createdAtMillis = now.toEpochMilli(),
            minutes = result.first,
            isSnow = snow,
            temperature = temp,
            confidence = result.second,
            threshold = if (prefs.aiRefine) baseThr * prefs.thresholdBias(place.id) else baseThr,
        )
        prefs.saveForecast(f)
        f
    }

    private fun loadRadar(lat: Double, lon: Double, now: Instant): RadarData {
        val start = now.minus(35, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val end = now.plus(125, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MINUTES)
        val url = "$BASE/radar?lat=$lat&lon=$lon&distance=12000&format=plain" +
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
        JSONObject(get("$BASE/current_weather?lat=$lat&lon=$lon")).getJSONObject("weather")

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "WeatherNow-Android")
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
