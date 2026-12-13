package de.kirakodo.weathernow.data

import android.content.Context
import de.kirakodo.weathernow.BuildConfigInfo
import org.json.JSONObject

/** Sieht bei GitHub nach, ob es eine neuere App-Version gibt (im Hintergrund alle 15 Min., bei offener App alle 2 Min. und bei jedem Öffnen). */
object UpdateChecker {
    const val APK_URL = "https://github.com/Kirakodo/WeatherNow/releases/latest/download/WeatherNow.apk"
    const val RELEASES_URL = "https://github.com/Kirakodo/WeatherNow/releases/latest"

    class Info(val version: String, val notes: String)

    /** Neuere Version oder null. force = Abstand ignorieren. */
    fun check(c: Context, prefs: Prefs, force: Boolean = false, maxAgeMs: Long = 3 * 3600_000L): Info? {
        if (de.kirakodo.weathernow.Store.APP_STORE) return null   // Store-Version: Updates nur über den Store
        val now = System.currentTimeMillis()
        if (force || now - prefs.updateCheckedAt > maxAgeMs || now < prefs.updateCheckedAt) {
            runCatching {
                // Schneller Weg ohne API-Limit: Weiterleitung von „releases/latest“ verrät die neueste Version
                val tag = latestTag() ?: JSONObject(RadarRepository.get("https://api.github.com/repos/Kirakodo/WeatherNow/releases/latest")).optString("tag_name")
                val v = tag.removePrefix("v")
                if (v.isNotBlank() && v != prefs.latestVersion) {
                    prefs.latestVersion = v
                    prefs.latestNotes = runCatching {
                        JSONObject(RadarRepository.get("https://api.github.com/repos/Kirakodo/WeatherNow/releases/latest")).optString("body").take(300)
                    }.getOrDefault("")
                }
                prefs.updateCheckedAt = now
            }
        }
        val latest = prefs.latestVersion
        return if (latest.isNotBlank() && newer(latest, BuildConfigInfo.versionName(c))) Info(latest, prefs.latestNotes) else null
    }

    private fun latestTag(): String? = runCatching {
        val c = java.net.URL(RELEASES_URL).openConnection() as java.net.HttpURLConnection
        c.instanceFollowRedirects = false
        c.requestMethod = "HEAD"
        c.connectTimeout = 10000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "WeatherNow-App")
        try { c.responseCode; c.getHeaderField("Location")?.substringAfterLast("/tag/", "")?.takeIf { it.isNotBlank() } } finally { c.disconnect() }
    }.getOrNull()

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
