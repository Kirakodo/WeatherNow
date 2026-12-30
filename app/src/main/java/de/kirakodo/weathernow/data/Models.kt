package de.kirakodo.weathernow.data

import org.json.JSONArray
import org.json.JSONObject

/** Ein gespeicherter Ort. id "gps" ist immer "Mein Standort". */
data class Place(
    val id: String,
    val name: String,
    val subtitle: String,
    val lat: Double,
    val lon: Double,
    val notify: Boolean,
    /** Volle Adresse (Straße, PLZ, Ort), bleibt beim Umbenennen erhalten. */
    val address: String = "",
) {
    val isGps get() = id == GPS_ID

    /** Adresse für die Anzeige; ältere Orte haben nur Name + Region. */
    val addressLine: String get() = when {
        isGps -> subtitle
        address.isNotBlank() -> address
        else -> listOf(name, subtitle).filter { it.isNotBlank() }.joinToString(", ")
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("subtitle", subtitle)
        .put("lat", lat).put("lon", lon).put("notify", notify).put("address", address)

    companion object {
        const val GPS_ID = "gps"
        fun fromJson(o: JSONObject) = Place(
            o.getString("id"), o.getString("name"), o.optString("subtitle"),
            o.getDouble("lat"), o.getDouble("lon"), o.optBoolean("notify", false),
            o.optString("address"),
        )
        fun listToJson(list: List<Place>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
        fun listFromJson(s: String?): List<Place> {
            if (s.isNullOrBlank()) return emptyList()
            val a = JSONArray(s)
            return (0 until a.length()).map { fromJson(a.getJSONObject(it)) }
        }
    }
}

/** Wetterstation, deren Regenmessung in die Meldung einfließt. confirms = sie bestätigt gerade schwachen Radar-Regen. */
data class Station(val name: String, val lat: Double, val lon: Double, val mm10: Float, val atMillis: Long, val confirms: Boolean) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("lat", lat).put("lon", lon).put("mm", mm10.toDouble()).put("at", atMillis).put("ok", confirms)

    companion object {
        fun fromJson(o: JSONObject) = Station(o.optString("name"), o.getDouble("lat"), o.getDouble("lon"), o.optDouble("mm", 0.0).toFloat(), o.optLong("at"), o.optBoolean("ok"))
    }
}

/**
 * Vorhersage für einen Ort: Niederschlag pro Minute (mm/h) für die nächsten 120 Minuten.
 * Index 0 = jetzt.
 */
data class Forecast(
    val placeId: String,
    val createdAtMillis: Long,
    val minutes: FloatArray,
    val isSnow: Boolean,
    val temperature: Double?,
    val confidence: Int,
    val threshold: Float,
    /** Woraus die Vorhersage zusammengesetzt ist, z. B. "DWD-Radar + 3 Wettermodelle" */
    val sources: String = "",
    /** Regenwahrscheinlichkeit der nächsten 2 Std. laut Ensemble in %, -1 = unbekannt */
    val chance: Int = -1,
    /** Aktive DWD-Warnung (Gewitter, Starkregen, Schnee …), leer = keine */
    val warning: String = "",
    /** Sonne: -1 = aus/unbekannt, 0 = keine in 6 Std., 1 = scheint, 2 = kommt um sunAtMillis */
    val sunState: Int = -1,
    val sunAtMillis: Long = 0L,
    /** Wann die Daten wirklich geladen wurden (bei offline weitergerechneter Vorhersage älter als createdAtMillis). */
    val dataAtMillis: Long = createdAtMillis,
    /** Nächste Wetterstation mit Regenmessung (nur Deutschland), für die Radar-Karte. */
    val station: Station? = null,
) {
    /** Daten älter als 5 Minuten (z. B. offline weitergezählt). */
    val stale: Boolean get() = System.currentTimeMillis() - dataAtMillis > 5 * 60_000L

    /**
     * Gespeicherte Vorhersage auf „jetzt“ vorrücken (offline): Minute 0 ist wieder die aktuelle Minute,
     * so zählt die Anzeige auch ohne Internet weiter. Ende der Daten = letzter Wert bleibt stehen.
     * null, wenn die Daten älter als die 2 Std. Vorhersage sind.
     */
    fun aged(now: Long = System.currentTimeMillis()): Forecast? {
        val k = ((now - createdAtMillis) / 60_000L).toInt()
        if (k <= 0) return this
        if (k >= minutes.size) return null
        val last = minutes.size - 1
        return copy(
            createdAtMillis = createdAtMillis + k * 60_000L,
            minutes = FloatArray(minutes.size) { minutes[minOf(it + k, last)] },
            dataAtMillis = dataAtMillis,
        )
    }

    val raining get() = minutes[0] >= threshold

    /** Minute (ab jetzt), in der Niederschlag beginnt, oder null. */
    val startMin: Int? get() = if (raining) 0 else minutes.indexOfFirst { it >= threshold }.takeIf { it >= 0 }

    /** Minute, ab der es wieder trocken ist (nach dem ersten Schauer), oder null wenn es länger anhält. */
    val endMin: Int?
        get() {
            val s = startMin ?: return null
            for (i in s until minutes.size) if (minutes[i] < threshold) return i
            return null
        }

    val peakMin: Int?
        get() {
            val s = startMin ?: return null
            val e = endMin ?: minutes.size
            var best = s
            for (i in s until e) if (minutes[i] > minutes[best]) best = i
            return best
        }

    val peakMmh: Float get() = peakMin?.let { minutes[it] } ?: 0f

    /** mm Niederschlag bis zum Ende des ersten Schauers. */
    val totalMm: Float
        get() {
            val s = startMin ?: return 0f
            val e = endMin ?: minutes.size
            var sum = 0f
            for (i in s until e) sum += minutes[i] / 60f
            return sum
        }

    val kind get() = if (isSnow) "Schnee" else "Regen"

    /** Kurzer Haupttext, z. B. "Regen beginnt in 14 Min". */
    fun headline(): String {
        val s = startMin
        return when {
            s == null -> "Kein ${kind} in den nächsten 2 Std."
            raining -> endMin?.let { "$kind endet in ${fmtMin(it)}" } ?: "$kind hält an"
            else -> "$kind beginnt in ${fmtMin(s)}"
        }
    }

    /** Zahl + Einheit für Ring, Widget und Status-Icon. */
    fun bigNumber(): Pair<String, String> {
        val s = startMin
        return when {
            s == null -> "0" to "mm"
            raining -> (endMin?.toString() ?: "120+") to "Min"
            else -> s.toString() to "Min"
        }
    }

    fun ringLabel(): String = when {
        startMin == null -> "Kein $kind"
        raining -> if (endMin != null) "$kind endet in" else "$kind hält an"
        else -> "$kind beginnt in"
    }

    fun toJson(): JSONObject = JSONObject()
        .put("placeId", placeId).put("created", createdAtMillis)
        .put("minutes", JSONArray().apply { minutes.forEach { put(it.toDouble()) } })
        .put("snow", isSnow).put("temp", temperature ?: JSONObject.NULL)
        .put("conf", confidence).put("thr", threshold.toDouble()).put("src", sources)
        .put("chance", chance).put("warn", warning)
        .put("sun", sunState).put("sunAt", sunAtMillis)
        .put("station", station?.toJson() ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject): Forecast {
            val a = o.getJSONArray("minutes")
            return Forecast(
                o.getString("placeId"), o.getLong("created"),
                FloatArray(a.length()) { a.getDouble(it).toFloat() },
                o.optBoolean("snow"), if (o.isNull("temp")) null else o.optDouble("temp"),
                o.optInt("conf", 70), o.optDouble("thr", 0.1).toFloat(), o.optString("src"),
                o.optInt("chance", -1), o.optString("warn"),
                o.optInt("sun", -1), o.optLong("sunAt", 0L),
                station = o.optJSONObject("station")?.let { runCatching { Station.fromJson(it) }.getOrNull() },
            )
        }

        fun fmtMin(m: Int): String = if (m >= 60) "${m / 60} Std. ${m % 60} Min" else "$m Min"
    }
}

fun intensityLabel(mmh: Float): String = when {
    mmh < 0.1f -> "trocken"
    mmh < 1f -> "leicht"
    mmh < 4f -> "mäßig"
    mmh < 10f -> "stark"
    else -> "sehr stark"
}

/** 0 = trocken, 1 leicht, 2 mäßig, 3 stark */
fun intensityLevel(mmh: Float, thr: Float): Int = when {
    mmh < thr -> 0
    mmh < 1f -> 1
    mmh < 4f -> 2
    else -> 3
}
