package de.kirakodo.weathernow.data

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Zweite Meinung zur Radar-Vorhersage: mehrere hochauflösende Wettermodelle in 15-Minuten-Schritten
 * über Open-Meteo (frei, ohne Schlüssel):
 *  - ICON-D2 (Deutscher Wetterdienst)
 *  - HARMONIE-AROME (KNMI, Niederlande)
 *  - HARMONIE-AROME (DMI, Dänemark)
 *  - AROME (Météo-France)
 *  - ICON-CH1 (MeteoSwiss, Süddeutschland/Alpen)
 *  - UKV 2 km (UK Met Office)
 *  - MET Nordic (MET Norway, Skandinavien)
 * Die Modelle sehen neu entstehende Schauer und schauen weiter voraus, das Radar ist für die nächsten
 * Minuten genauer. Die App mischt beides je nach Vorlaufzeit.
 */
object WeatherModels {
    val MODELS: Map<String, String> get() = RemoteConfig.models() ?: BUILTIN
    private val BUILTIN = linkedMapOf(
        "icon_d2" to "DWD ICON-D2",
        "knmi_harmonie_arome_europe" to "KNMI",
        "dmi_harmonie_arome_europe" to "DMI",
        "meteofrance_arome_france_hd" to "Météo-France",
        "meteoswiss_icon_ch1" to "MeteoSwiss",
        "ukmo_uk_deterministic_2km" to "UK Met Office",
        "metno_nordic" to "MET Nordic",
    )

    class Result(
        /** mm/h pro Minute (0..120) je Modell, nur Modelle mit Daten für diesen Ort */
        val perModel: Map<String, FloatArray>,
        /** Anteil Schnee am Niederschlag der nächsten 2 Std. (0..1), null wenn kein Niederschlag */
        val snowShare: Float?,
        val temperature: Double?,
    ) {
        /** Mittlerer Wert (Median) der Modelle pro Minute. */
        fun consensus(): FloatArray {
            val n = Refiner.MINUTES
            return FloatArray(n) { m ->
                val v = perModel.values.map { it[m] }.sorted()
                if (v.isEmpty()) 0f else if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2f
            }
        }
        /** Wie viele Modelle in der nächsten Stunde Niederschlag über der Schwelle sehen. */
        fun wetCount(thr: Float, until: Int = 60) = perModel.values.count { a -> (0..until).any { a[it] >= thr } }
    }

    fun load(lat: Double, lon: Double, now: Instant = Instant.now()): Result? {
        val per = LinkedHashMap<String, FloatArray>()
        var precipSum = 0.0; var snowSum = 0.0; var temp: Double? = null
        // Jedes Modell einzeln abfragen: fällt eins aus oder deckt den Ort nicht ab, zählen die anderen trotzdem.
        // Antworten 10 Min. zwischenspeichern (Modelle rechnen nur stündlich neu), spart Abfragen im Hintergrund.
        for (key in MODELS.keys) runCatching {
            val url = String.format(
                java.util.Locale.ROOT,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&minutely_15=precipitation,snowfall,temperature_2m" +
                    "&models=%s&forecast_minutely_15=12&past_minutely_15=1&timezone=UTC",
                lat, lon, key,
            )
            val j = JSONObject(RadarRepository.cachedGet(url, 10 * 60_000L)).getJSONObject("minutely_15")
            val times = j.getJSONArray("time")
            val ends = LongArray(times.length()) { LocalDateTime.parse(times.getString(it)).toEpochSecond(ZoneOffset.UTC) }
            val p = j.optJSONArray("precipitation") ?: j.optJSONArray("precipitation_$key") ?: return@runCatching
            val s = j.optJSONArray("snowfall") ?: j.optJSONArray("snowfall_$key")
            val t = j.optJSONArray("temperature_2m") ?: j.optJSONArray("temperature_2m_$key")
            if ((0 until p.length()).all { p.isNull(it) }) return@runCatching // Modell deckt den Ort nicht ab
            per[key] = FloatArray(Refiner.MINUTES) { m ->
                val ts = now.epochSecond + m * 60L
                // Wert = Summe der 15 Minuten vor dem Zeitstempel
                val i = ends.indexOfFirst { ts <= it && ts > it - 900 }
                if (i < 0 || p.isNull(i)) 0f else (p.getDouble(i) * 4).toFloat()
            }
            for (i in ends.indices) if (ends[i] > now.epochSecond && ends[i] <= now.epochSecond + 7200) {
                if (!p.isNull(i)) precipSum += p.getDouble(i)
                if (s != null && !s.isNull(i)) snowSum += s.getDouble(i) * 10.0 / 7.0 // cm Schnee -> mm Wasser
            }
            if (temp == null && t != null) {
                val i = ends.indexOfFirst { it >= now.epochSecond }
                if (i >= 0 && !t.isNull(i)) temp = t.getDouble(i)
            }
        }
        if (per.isEmpty()) return null
        val share = if (precipSum > 0.05) (snowSum / precipSum).coerceIn(0.0, 1.0).toFloat() else null
        return Result(per, share, temp)
    }
}
