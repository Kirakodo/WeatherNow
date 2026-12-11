package de.kirakodo.weathernow.data

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * Zusätzliche freie Quellen (ohne Schlüssel), die die Ansage absichern:
 *  - DWD-Warnungen (über Bright Sky): Gewitter, Starkregen, Dauerregen, Schnee, Hagel
 *  - ICON-D2-Ensemble (DWD, 20 Läufe, über Open-Meteo): Regenwahrscheinlichkeit der nächsten 2 Std.
 *  - MET-Norway-Nowcast: zweite Radar-Hochrechnung, nur Skandinavien und Umgebung
 * Jede Quelle ist optional. Fällt sie aus oder deckt sie den Ort nicht ab, gibt sie null zurück.
 */
object ExtraSources {

    class Warning(val title: String, val kind: String, val severity: String)

    /** Aktive DWD-Warnung zu Niederschlag/Gewitter, die in den nächsten 2 Std. gilt. */
    fun dwdWarning(lat: Double, lon: Double, now: Instant): Warning? = runCatching {
        val url = String.format(java.util.Locale.ROOT, "https://api.brightsky.dev/alerts?lat=%.4f&lon=%.4f", lat, lon)
        val arr = JSONObject(RadarRepository.cachedGet(url, 10 * 60_000L)).optJSONArray("alerts") ?: return null
        val rank = mapOf("extreme" to 4, "severe" to 3, "moderate" to 2, "minor" to 1)
        var best: Warning? = null
        var bestRank = 0
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            val ev = a.optString("event_de").lowercase()
            val kind = when {
                "gewitter" in ev || "hagel" in ev -> "storm"
                "schnee" in ev -> "snow"
                "regen" in ev -> "rain"
                else -> continue
            }
            val onset = parse(a.optString("onset"))
            val expires = parse(a.optString("expires"))
            if (onset != null && onset.isAfter(now.plusSeconds(7200))) continue
            if (expires != null && expires.isBefore(now)) continue
            val r = rank[a.optString("severity").lowercase()] ?: 1
            if (r > bestRank) {
                bestRank = r
                val title = a.optString("headline_de").ifBlank { a.optString("event_de") }
                best = Warning(title, kind, a.optString("severity"))
            }
        }
        best
    }.getOrNull()

    /** Anteil der ICON-D2-Ensemble-Läufe (0..1), die in den nächsten 2 Std. mind. 0,1 mm bringen. */
    fun rainChance(lat: Double, lon: Double, now: Instant): Float? = runCatching {
        val url = String.format(
            java.util.Locale.ROOT,
            "https://ensemble-api.open-meteo.com/v1/ensemble?latitude=%.3f&longitude=%.3f&hourly=precipitation" +
                "&models=icon_d2&forecast_days=1&timezone=UTC",
            lat, lon,
        )
        val h = JSONObject(RadarRepository.cachedGet(url, 20 * 60_000L)).getJSONObject("hourly")
        val times = h.getJSONArray("time")
        val ends = LongArray(times.length()) { LocalDateTime.parse(times.getString(it)).toEpochSecond(ZoneOffset.UTC) }
        // Stundenwert = Summe der Stunde vor dem Zeitstempel -> Stunden, die mit den nächsten 2 Std. überlappen
        val idx = ends.indices.filter { ends[it] > now.epochSecond && ends[it] - 3600 < now.epochSecond + 7200 }
        if (idx.isEmpty()) return null
        var total = 0
        var wet = 0
        val keys = h.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k != "precipitation" && !k.startsWith("precipitation_member")) continue
            val a = h.getJSONArray(k)
            if (idx.all { a.isNull(it) }) continue
            total++
            if (idx.any { !a.isNull(it) && a.getDouble(it) >= 0.1 }) wet++
        }
        if (total < 5) null else wet.toFloat() / total
    }.getOrNull()

    /** MET-Norway-Radar-Nowcast in mm/h pro Minute (0..120), null außerhalb der Abdeckung. */
    fun metNowcast(lat: Double, lon: Double, now: Instant): FloatArray? = runCatching {
        val url = String.format(java.util.Locale.ROOT, "https://api.met.no/weatherapi/nowcast/2.0/complete?lat=%.4f&lon=%.4f", lat, lon)
        val p = JSONObject(RadarRepository.cachedGet(url, 4 * 60_000L)).getJSONObject("properties")
        val cov = p.optJSONObject("meta")?.optString("radar_coverage") ?: ""
        if (cov.isNotEmpty() && cov != "ok") return null
        val ts = p.getJSONArray("timeseries")
        val t = LongArray(ts.length()) { OffsetDateTime.parse(ts.getJSONObject(it).getString("time")).toEpochSecond() }
        val v = DoubleArray(ts.length()) {
            ts.getJSONObject(it).getJSONObject("data").getJSONObject("instant").getJSONObject("details")
                .optDouble("precipitation_rate", Double.NaN)
        }
        if (t.isEmpty() || v.all { it.isNaN() }) return null
        FloatArray(Refiner.MINUTES) { m ->
            val s = now.epochSecond + m * 60L
            if (s > t.last() + 300) return@FloatArray Float.NaN // keine Daten mehr
            val i = t.indexOfLast { it <= s }.coerceAtLeast(0)
            val j = (i + 1).coerceAtMost(t.size - 1)
            val a = v[i].takeIf { !it.isNaN() } ?: 0.0
            val b = v[j].takeIf { !it.isNaN() } ?: a
            val k = if (j == i) 0.0 else ((s - t[i]).toDouble() / (t[j] - t[i])).coerceIn(0.0, 1.0)
            (a + (b - a) * k).toFloat()
        }
    }.getOrNull()

    private fun parse(s: String?): Instant? =
        if (s.isNullOrBlank() || s == "null") null else runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()
}
