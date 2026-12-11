package de.kirakodo.weathernow.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * Unsichtbare Updates: Einstellungen, die die App aus dem Repo (config/app.json) lädt.
 * Damit lassen sich ohne neue App-Version ändern: Hinweis-Banner, Regen-Schwellen,
 * Gewichtung der Wettermodelle, Liste der Modelle, Radarfarben.
 * Fehlt die Datei oder ist sie kaputt, gelten die eingebauten Standardwerte.
 */
object RemoteConfig {
    private const val URL = "https://raw.githubusercontent.com/Kirakodo/WeatherNow/main/config/app.json"
    private const val PREFS = "remote_config"
    private const val ENABLED = false

    class Notice(val id: String, val title: String, val text: String, val url: String?)

    @Volatile private var json = JSONObject()
    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice

    fun init(c: Context) {
        val sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        apply(c, sp.getString("json", null))
    }

    /** Höchstens alle 30 Min. neu laden (force = sofort). Läuft im Hintergrund-Thread. */
    fun refresh(c: Context, force: Boolean = false) {
        // Abgeschaltet: Nachladen von Einstellungen aus dem Netz + Selbst-Update stuft Play Protect als verdächtig ein.
        if (!ENABLED) return
        val sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - sp.getLong("at", 0) < 30 * 60_000L) return
        runCatching {
            val text = RadarRepository.get("$URL?t=${now / 60_000}")
            JSONObject(text) // nur gültiges JSON übernehmen
            sp.edit().putString("json", text).putLong("at", now).apply()
            apply(c, text)
        }
    }

    private fun apply(c: Context, text: String?) {
        json = text?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        val n = json.optJSONObject("notice")
        val dismissed = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("dismissed", "")
        _notice.value = n?.takeIf { it.optString("text").isNotBlank() && it.optString("id") != dismissed }?.let {
            Notice(it.optString("id"), it.optString("title"), it.optString("text"), it.optString("url").ifBlank { null })
        }
    }

    fun dismissNotice(c: Context) {
        val id = _notice.value?.id ?: return
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("dismissed", id).apply()
        _notice.value = null
    }

    private fun f(section: String, key: String, def: Float): Float =
        json.optJSONObject(section)?.optDouble(key, def.toDouble())?.toFloat()?.takeIf { !it.isNaN() } ?: def

    // Vorhersage
    val rainThreshold get() = f("forecast", "rainThreshold", 0.2f)
    val drizzleThreshold get() = f("forecast", "drizzleThreshold", 0.5f)
    val heavyThreshold get() = f("forecast", "heavyThreshold", 5f)
    val modelWeightStart get() = f("forecast", "modelWeightStart", 0.05f).coerceIn(0f, 1f)
    val modelWeightEnd get() = f("forecast", "modelWeightEnd", 0.45f).coerceIn(0f, 1f)

    /** Modell-ID -> Anzeigename, oder null = eingebaute Liste. */
    fun models(): Map<String, String>? {
        val o = json.optJSONObject("forecast")?.optJSONObject("models") ?: return null
        val m = linkedMapOf<String, String>()
        o.keys().forEach { k -> m[k] = o.optString(k, k) }
        return m.takeIf { it.isNotEmpty() }
    }

    // Radar
    val radarBlur get() = f("radar", "blur", 2f).toInt().coerceIn(0, 6)

    /** Farbstufen: mm/h -> [Deckkraft, Rot, Grün, Blau], oder null = eingebaut. */
    fun radarColors(): Pair<FloatArray, Array<IntArray>>? = runCatching {
        val arr = json.optJSONObject("radar")?.optJSONArray("colors") ?: return null
        if (arr.length() < 2) return null
        val stops = FloatArray(arr.length())
        val cols = Array(arr.length()) { i ->
            val e = arr.getJSONArray(i) // [mmh, a, r, g, b]
            stops[i] = e.getDouble(0).toFloat()
            IntArray(4) { k -> e.getInt(k + 1).coerceIn(0, 255) }
        }
        if ((1 until stops.size).any { stops[it] <= stops[it - 1] } || stops[0] <= 0f) null else stops to cols
    }.getOrNull()
}
