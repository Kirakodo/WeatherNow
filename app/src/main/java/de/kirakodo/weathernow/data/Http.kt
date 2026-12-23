package de.kirakodo.weathernow.data

import java.net.HttpURLConnection
import java.net.URL

/** Einfacher GET-Abruf für alle Wetterdienste. */
object Http {
    class StatusException(val code: Int) : Exception("HTTP $code")

    fun text(url: String): String = bytes(url, "application/json").toString(Charsets.UTF_8)

    fun bytes(url: String, accept: String = "*/*"): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        // MET Norway verlangt eine Kennung mit Kontaktweg im User-Agent
        c.setRequestProperty("User-Agent", "WeatherNow-Android github.com/Kirakodo/WeatherNow")
        c.setRequestProperty("Accept", accept)
        try {
            if (c.responseCode !in 200..299) throw StatusException(c.responseCode)
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private class Cached(val at: Long, val text: String)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Cached>()

    /** Wie text(), aber die Antwort wird ttlMs lang im Speicher gehalten. */
    fun cachedText(url: String, ttlMs: Long): String {
        val now = System.currentTimeMillis()
        cache[url]?.let { if (now - it.at < ttlMs) return it.text }
        val text = text(url)
        if (cache.size > 60) cache.entries.removeIf { now - it.value.at > 30 * 60_000L }
        cache[url] = Cached(now, text)
        return text
    }
}
