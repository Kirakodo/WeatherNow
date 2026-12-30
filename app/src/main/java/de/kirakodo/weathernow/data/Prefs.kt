package de.kirakodo.weathernow.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK }

class Prefs(context: Context) {
    private val sp: SharedPreferences = context.applicationContext.getSharedPreferences("wn", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(sp.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM)
        set(v) = sp.edit().putString("theme", v.name).apply()

    // Heimat-Adresse (für die eigene Wetterstation)
    var homeLabel: String
        get() = sp.getString("homeLabel", "")!!
        set(v) = sp.edit().putString("homeLabel", v).apply()
    var homeLat: Double
        get() = java.lang.Double.longBitsToDouble(sp.getLong("homeLat", java.lang.Double.doubleToRawLongBits(Double.NaN)))
        set(v) = sp.edit().putLong("homeLat", java.lang.Double.doubleToRawLongBits(v)).apply()
    var homeLon: Double
        get() = java.lang.Double.longBitsToDouble(sp.getLong("homeLon", java.lang.Double.doubleToRawLongBits(Double.NaN)))
        set(v) = sp.edit().putLong("homeLon", java.lang.Double.doubleToRawLongBits(v)).apply()
    val hasHome get() = !homeLat.isNaN() && !homeLon.isNaN()

    /** Alte Tuya-Zugangsdaten (Funktion entfernt) vom Gerät löschen. */
    fun dropTuya() {
        if (!sp.contains("tuyaId") && !sp.contains("tuyaSecret")) return
        val e = sp.edit()
        listOf("tuyaRegion", "tuyaId", "tuyaSecret", "tuyaDevice", "tuyaAtHome", "tuyaLast", "tuyaRainTotal", "tuyaRainTotalAt").forEach { e.remove(it) }
        e.apply()
    }

    var pushEnabled: Boolean
        get() = sp.getBoolean("push", true)
        set(v) = sp.edit().putBoolean("push", v).apply()

    var leadMinutes: Int
        get() = sp.getInt("lead", 15)
        set(v) = sp.edit().putInt("lead", v).apply()

    var notifyEnd: Boolean
        get() = sp.getBoolean("notifyEnd", true)
        set(v) = sp.edit().putBoolean("notifyEnd", v).apply()

    var pushStart: Boolean
        get() = sp.getBoolean("pushStart", true)
        set(v) = sp.edit().putBoolean("pushStart", v).apply()

    var pushHeavy: Boolean
        get() = sp.getBoolean("pushHeavy", true)
        set(v) = sp.edit().putBoolean("pushHeavy", v).apply()

    var pushPause: Boolean
        get() = sp.getBoolean("pushPause", false)
        set(v) = sp.edit().putBoolean("pushPause", v).apply()

    /** Sonnen-Vorhersage (Anzeige + Push), Standard aus */
    var sunForecast: Boolean
        get() = sp.getBoolean("sun", false)
        set(v) = sp.edit().putBoolean("sun", v).apply()

    fun sunAlerted(placeId: String) = sp.getBoolean("sunAlerted_$placeId", false)
    fun setSunAlerted(placeId: String, v: Boolean) = sp.edit().putBoolean("sunAlerted_$placeId", v).apply()

    /** Gewitter-Meldungen für Orte mit Glocke, Standard aus */
    var pushStorm: Boolean
        get() = sp.getBoolean("pushStorm", false)
        set(v) = sp.edit().putBoolean("pushStorm", v).apply()

    /** Umkreis in km, in dem Gewitter gemeldet werden */
    var stormRadius: Int
        get() = sp.getInt("stormRadius", 50)
        set(v) = sp.edit().putInt("stormRadius", v).apply()

    /** Gewitter auf der Radar-Karte zeigen */
    var stormMap: Boolean
        get() = sp.getBoolean("stormMap", false)
        set(v) = sp.edit().putBoolean("stormMap", v).apply()

    /** Höchste schon gemeldete Stufe der laufenden Gewitterlage (0 = keine) und wann zuletzt eines in der Nähe war. */
    fun stormStage(placeId: String) = sp.getInt("stormStage_$placeId", 0)
    fun stormSeenAt(placeId: String) = sp.getLong("stormSeen_$placeId", 0L)
    fun setStorm(placeId: String, stage: Int, seenAt: Long) =
        sp.edit().putInt("stormStage_$placeId", stage).putLong("stormSeen_$placeId", seenAt).apply()

    var dailySummary: Boolean
        get() = sp.getBoolean("daily", false)
        set(v) = sp.edit().putBoolean("daily", v).apply()

    var dailyHour: Int
        get() = sp.getInt("dailyHour", 7)
        set(v) = sp.edit().putInt("dailyHour", v).apply()

    // ---------- App-Update ----------
    var updateCheckedAt: Long
        get() = sp.getLong("updAt", 0L)
        set(v) = sp.edit().putLong("updAt", v).apply()
    var latestVersion: String
        get() = sp.getString("updVer", "")!!
        set(v) = sp.edit().putString("updVer", v).apply()
    var latestNotes: String
        get() = sp.getString("updNotes", "")!!
        set(v) = sp.edit().putString("updNotes", v).apply()
    var askedBattery: Boolean
        get() = sp.getBoolean("askedBattery", false)
        set(v) = sp.edit().putBoolean("askedBattery", v).apply()

    /** Android wurde schon nach „Immer zulassen“ gefragt (danach geht es nur noch über die App-Einstellungen). */
    var askedBgLocation: Boolean
        get() = sp.getBoolean("askedBgLoc", false)
        set(v) = sp.edit().putBoolean("askedBgLoc", v).apply()
    var bgLocationHintOff: Boolean
        get() = sp.getBoolean("bgLocHintOff", false)
        set(v) = sp.edit().putBoolean("bgLocHintOff", v).apply()

    var pushUpdate: Boolean
        get() = sp.getBoolean("pushUpdate", true)
        set(v) = sp.edit().putBoolean("pushUpdate", v).apply()

    var ignoreDrizzle: Boolean
        get() = sp.getBoolean("ignoreDrizzle", false)
        set(v) = sp.edit().putBoolean("ignoreDrizzle", v).apply()

    var quietHours: Boolean
        get() = sp.getBoolean("quiet", false)
        set(v) = sp.edit().putBoolean("quiet", v).apply()

    var aiRefine: Boolean
        get() = sp.getBoolean("ai", true)
        set(v) = sp.edit().putBoolean("ai", v).apply()

    var liveStatus: Boolean
        get() = sp.getBoolean("live", false)
        set(v) = sp.edit().putBoolean("live", v).apply()

    /** Regenfarben der Radar-Karte: false = Blau, true = Klassisch (grün, gelb, rot) */
    var mapClassic: Boolean
        get() = sp.getBoolean("mapClassic", false)
        set(v) = sp.edit().putBoolean("mapClassic", v).apply()

    /** 0 = Dunkel, 1 = Satellit, 2 = Hell, -1 = noch nicht gewählt (richtet sich nach dem Design der App) */
    var mapStyle: Int
        get() = sp.getInt("mapStyle", -1)
        set(v) = sp.edit().putInt("mapStyle", v).apply()

    // ---------- Optionaler AMP-Server ----------
    var ampUrl: String
        get() = sp.getString("ampUrl", "")!!
        set(v) = sp.edit().putString("ampUrl", v).apply()
    var ampToken: String
        get() = sp.getString("ampToken", "")!!
        set(v) = sp.edit().putString("ampToken", v).apply()
    var ampFingerprint: String
        get() = sp.getString("ampFp", "")!!
        set(v) = sp.edit().putString("ampFp", v).apply()
    var ampDevice: String
        get() = sp.getString("ampDevice", "")!!
        set(v) = sp.edit().putString("ampDevice", v).apply()
    var ampStatus: String
        get() = sp.getString("ampStatus", "")!!
        set(v) = sp.edit().putString("ampStatus", v).apply()

    var selectedPlaceId: String
        get() = sp.getString("selected", Place.GPS_ID)!!
        set(v) = sp.edit().putString("selected", v).apply()

    var places: List<Place>
        get() {
            val list = Place.listFromJson(sp.getString("places", null))
            return if (list.none { it.isGps }) listOf(defaultGps()) + list else list
        }
        set(v) = sp.edit().putString("places", Place.listToJson(v)).apply()

    fun updatePlace(p: Place) {
        val l = places.toMutableList()
        val i = l.indexOfFirst { it.id == p.id }
        if (i >= 0) l[i] = p else l.add(p)
        places = l
    }

    fun removePlace(id: String) {
        if (id == Place.GPS_ID) return
        places = places.filterNot { it.id == id }
        if (id == HOME_ID) { homeLabel = ""; homeLat = Double.NaN; homeLon = Double.NaN }
    }

    /**
     * Heimat-Adresse setzen: erscheint als fester Ort gleich nach „Mein Standort“.
     * Es gibt nur ein Zuhause: ein bisheriges Zuhause wird wieder ein normaler Ort.
     */
    fun setHome(label: String, lat: Double, lon: Double, name: String? = null, notify: Boolean? = null) {
        homeLabel = label; homeLat = lat; homeLon = lon
        val old = places.firstOrNull { it.id == HOME_ID }
        val home = Place(HOME_ID, name?.ifBlank { null } ?: old?.name?.ifBlank { null } ?: "Zuhause", label, lat, lon, notify ?: old?.notify ?: true, label)
        val l = places.filterNot { it.id == HOME_ID }.toMutableList()
        // altes Zuhause an anderer Stelle als normalen Ort behalten
        if (old != null && (Math.abs(old.lat - lat) > 0.003 || Math.abs(old.lon - lon) > 0.004)) {
            val id = "p_${"%.5f".format(java.util.Locale.ROOT, old.lat)}_${"%.5f".format(java.util.Locale.ROOT, old.lon)}"
            if (l.none { it.id == id }) l.add(old.copy(id = id, address = old.addressLine))
        }
        val gps = l.indexOfFirst { it.isGps }
        l.add(if (gps >= 0) gps + 1 else 0, home)
        places = l
    }

    /** Zuhause wieder zu einem normalen Ort machen (Name, Adresse und Push bleiben). */
    fun unsetHome() {
        val old = places.firstOrNull { it.id == HOME_ID } ?: return
        val id = "p_${"%.5f".format(java.util.Locale.ROOT, old.lat)}_${"%.5f".format(java.util.Locale.ROOT, old.lon)}"
        places = places.map { if (it.id == HOME_ID) old.copy(id = id, address = old.addressLine) else it }
        homeLabel = ""; homeLat = Double.NaN; homeLon = Double.NaN
        if (selectedPlaceId == HOME_ID) selectedPlaceId = id
    }

    fun clearHome() = removePlace(HOME_ID)

    companion object { const val HOME_ID = "home" }

    fun selectedPlace(): Place = places.firstOrNull { it.id == selectedPlaceId } ?: places.first()

    private fun defaultGps() = Place(Place.GPS_ID, "Mein Standort", "Standort wird ermittelt", 52.52, 13.405, true)

    // ---------- Vorhersage-Cache ----------
    fun saveForecast(f: Forecast) = sp.edit().putString("fc_${f.placeId}", f.toJson().toString()).apply()
    fun loadForecast(placeId: String): Forecast? =
        sp.getString("fc_$placeId", null)?.let { runCatching { Forecast.fromJson(JSONObject(it)) }.getOrNull() }

    // ---------- Benachrichtigungen: nicht doppelt melden ----------
    /** Für diesen Ort wurde zum aktuellen Regen schon gewarnt (bis es wieder trocken ist). */
    fun rainAlerted(placeId: String) = sp.getBoolean("alerted_$placeId", false)
    fun setRainAlerted(placeId: String, v: Boolean) = sp.edit().putBoolean("alerted_$placeId", v).apply()

    /** Letzte Hintergrund-Prüfung (zum Nachsehen in den Einstellungen). */
    var lastCheckAt: Long
        get() = sp.getLong("lastCheckAt", 0L)
        set(v) = sp.edit().putLong("lastCheckAt", v).apply()
    var lastCheckInfo: String
        get() = sp.getString("lastCheckInfo", "")!!
        set(v) = sp.edit().putString("lastCheckInfo", v).apply()

    // in Reihenfolge gespeichert, damit beim Kürzen nur die ältesten Einträge wegfallen
    private fun notifiedList(): List<String> {
        val l = sp.getString("notifiedList", null)?.split('\n')?.filter { it.isNotBlank() }
        return l ?: sp.getStringSet("notified", emptySet())!!.toList()
    }
    fun wasNotified(key: String): Boolean = key in notifiedList()
    fun markNotified(key: String) {
        val l = (notifiedList().filterNot { it == key } + key).takeLast(300)
        sp.edit().putString("notifiedList", l.joinToString("\n")).remove("notified").apply()
    }

    // ---------- KI: pro Ort gelernte Korrektur ----------
    /** Faktor für die Regenschwelle (lernt aus "Regnet es gerade?"). 1.0 = neutral. */
    fun thresholdBias(placeId: String): Float = sp.getFloat("bias_$placeId", 1f)
    fun setThresholdBias(placeId: String, v: Float) = sp.edit().putFloat("bias_$placeId", v.coerceIn(0.3f, 4f)).apply()
    fun feedbackCount(placeId: String): Int = sp.getInt("fbn_$placeId", 0)
    fun incFeedback(placeId: String) = sp.edit().putInt("fbn_$placeId", feedbackCount(placeId) + 1).apply()
    fun hitRate(placeId: String): Float = sp.getFloat("hit_$placeId", 0.8f)
    fun setHitRate(placeId: String, v: Float) = sp.edit().putFloat("hit_$placeId", v).apply()
}
