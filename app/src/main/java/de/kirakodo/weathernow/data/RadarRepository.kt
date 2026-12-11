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
        val models = WeatherModels.load(place.lat, place.lon, now)
        // Eigene Tuya-Wetterstation am Heimatort (optional, Experten-Menü)
        val home = TuyaClient.forPlace(prefs, place.lat, place.lon)
        val temp = home?.tempC ?: current?.optDouble("temperature")?.takeIf { !it.isNaN() } ?: models?.temperature
        val cond = current?.optString("condition") ?: ""
        // Schnee: Station meldet Schnee, sonst sagen die Modelle, ob es als Schnee fällt; erst zuletzt die Temperatur
        val snow = cond == "snow" || cond == "sleet" ||
            (models?.snowShare?.let { it >= 0.5f } ?: (cond != "rain" && temp != null && temp <= 0.5))

        val baseThr = if (prefs.ignoreDrizzle) RemoteConfig.drizzleThreshold else RemoteConfig.rainThreshold
        val result = if (prefs.aiRefine) {
            Refiner.refine(radar, now, baseThr * prefs.thresholdBias(place.id), prefs.hitRate(place.id))
        } else {
            Refiner.plain(radar, now) to 75
        }
        val thr = if (prefs.aiRefine) baseThr * prefs.thresholdBias(place.id) else baseThr
        val minutes = result.first
        var conf = result.second
        val sources = mutableListOf("DWD-Radar")
        // Optional: stärkere KI-Vorhersage vom eigenen AMP-Server dazumischen (die App braucht ihn nicht).
        val server = if (prefs.aiRefine) AmpClient.forecast(prefs, place.lat, place.lon) else null
        if (server != null) {
            val w = (0.35f + 0.4f * (server.confidence / 100f)).coerceIn(0.35f, 0.75f)
            for (i in minutes.indices) if (i < server.minutes.size) minutes[i] = (1 - w) * minutes[i] + w * server.minutes[i]
            conf = ((conf + server.confidence) / 2 + 5).coerceAtMost(98)
            sources += "AMP-Server"
        }
        // Zweite Meinung: Wettermodelle. Nahe Minuten zählt das Radar, weiter weg die Modelle mehr.
        if (models != null && prefs.aiRefine) {
            val cons = models.consensus()
            val radarWetHour = (0..60).any { minutes[it] >= thr }
            val modelsWet = models.wetCount(thr)
            // Radar sieht nur schwachen Niederschlag, kein Modell sieht etwas -> wahrscheinlich Fehlecho/Verdunstung
            if (modelsWet == 0 && radarWetHour && (0..60).maxOf { minutes[it] } < 1.0f) {
                for (i in 0..60) minutes[i] *= 0.5f
                conf = (conf - 8).coerceAtLeast(35)
            }
            for (i in minutes.indices) {
                val w = RemoteConfig.modelWeightStart + (RemoteConfig.modelWeightEnd - RemoteConfig.modelWeightStart) * (i / 120f)
                minutes[i] = (1 - w) * minutes[i] + w * cons[i]
            }
            val agree = radarWetHour == (modelsWet * 2 >= models.perModel.size)
            conf = (conf + if (agree) 5 else -5).coerceIn(30, 97)
            sources += models.perModel.keys.joinToString(", ") { WeatherModels.MODELS[it] ?: it }
        }
        // Abgleich mit der nächsten Wetterstation: misst sie gerade nichts, ist schwacher Radar-Niederschlag
        // oft nur in der Höhe (kommt nicht am Boden an) -> die nächsten Minuten als trocken werten.
        val stationPrecip = current?.optDouble("precipitation_10")?.takeIf { !it.isNaN() }
        val stationWet = cond in setOf("rain", "snow", "sleet", "hail") || (stationPrecip ?: 0.0) > 0.0
        if (current != null && !stationWet && minutes[0] >= thr && minutes[0] < 1.5f) {
            for (i in 0 until 10) if (minutes[i] < 1.5f) minutes[i] = 0f
            conf = (conf - 10).coerceAtLeast(40)
        }
        if (current != null) sources += "Wetterstation"
        // Eigene Station misst Regen, Radar sieht noch nichts -> jetzt regnet es wirklich
        val homeRain = home?.rainMmh
        if (homeRain != null) {
            if (homeRain >= 0.1 && minutes[0] < thr) {
                for (i in 0 until 5) minutes[i] = maxOf(minutes[i], maxOf(thr, homeRain.toFloat()))
            } else if (homeRain < 0.05 && minutes[0] >= thr && minutes[0] < 1.5f) {
                for (i in 0 until 10) if (minutes[i] < 1.5f) minutes[i] = 0f
            }
        }
        if (home != null) { sources += "Eigene Wetterstation"; conf = (conf + 3).coerceAtMost(98) }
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
        )
        prefs.saveForecast(f)
        f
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
