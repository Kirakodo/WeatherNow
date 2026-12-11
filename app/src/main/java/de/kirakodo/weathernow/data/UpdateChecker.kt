package de.kirakodo.weathernow.data

import android.content.Context
import de.kirakodo.weathernow.BuildConfigInfo
import org.json.JSONObject

/** Sieht bei GitHub nach, ob es eine neuere App-Version gibt (höchstens alle 3 Stunden). */
object UpdateChecker {
    const val APK_URL = "https://github.com/Kirakodo/WeatherNow/releases/latest/download/WeatherNow.apk"
    const val RELEASES_URL = "https://github.com/Kirakodo/WeatherNow/releases/latest"

    class Info(val version: String, val notes: String)

    /** Neuere Version oder null. force = Abstand ignorieren. */
    fun check(c: Context, prefs: Prefs, force: Boolean = false): Info? {
        val now = System.currentTimeMillis()
        if (force || now - prefs.updateCheckedAt > 3 * 3600_000L) {
            runCatching {
                val j = JSONObject(RadarRepository.get("https://api.github.com/repos/Kirakodo/WeatherNow/releases/latest"))
                prefs.latestVersion = j.optString("tag_name").removePrefix("v")
                prefs.latestNotes = j.optString("body").take(300)
                prefs.updateCheckedAt = now
            }
        }
        val latest = prefs.latestVersion
        return if (latest.isNotBlank() && newer(latest, BuildConfigInfo.versionName(c))) Info(latest, prefs.latestNotes) else null
    }

    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}
