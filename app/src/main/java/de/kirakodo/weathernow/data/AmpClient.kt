package de.kirakodo.weathernow.data

import android.os.Build
import org.json.JSONObject
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Optionaler AMP-Server. Die App läuft komplett ohne ihn; ist er eingerichtet und erreichbar,
 * holt sie sich zusätzlich seine KI-Vorhersage und mischt sie mit der eigenen.
 * Das Server-Zertifikat ist selbst erstellt: beim Verbinden wird sein Fingerabdruck gemerkt
 * und danach nur noch genau dieses Zertifikat akzeptiert.
 */
object AmpClient {
    class ServerForecast(val minutes: FloatArray, val confidence: Int)

    /** Verbindet mit Adresse + Schlüssel. Gibt null bei Erfolg zurück, sonst eine Fehlermeldung. */
    fun connect(prefs: Prefs, rawUrl: String, key: String): String? {
        val base = normalize(rawUrl) ?: return "Adresse ungültig (Beispiel: https://1.2.3.4:8780)"
        if (key.trim().length < 12) return "Schlüssel zu kurz (mind. 12 Zeichen)"
        return try {
            val fp = fetchFingerprint(base)
            val body = JSONObject().put("key", key.trim()).put("name", deviceName()).toString()
            val (code, text) = request(base, "/api/login", "POST", body, null, fp)
            val j = runCatching { JSONObject(text) }.getOrNull()
            if (code != 200 || j == null) return j?.optString("message")?.ifBlank { null } ?: "Server antwortet mit Fehler $code"
            prefs.ampUrl = base
            prefs.ampFingerprint = fp
            prefs.ampToken = j.getString("token")
            prefs.ampDevice = j.optString("device")
            prefs.ampStatus = "Verbunden"
            null
        } catch (e: Exception) {
            "Server nicht erreichbar: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun disconnect(prefs: Prefs) {
        val url = prefs.ampUrl; val tok = prefs.ampToken; val fp = prefs.ampFingerprint
        if (url.isNotBlank() && tok.isNotBlank()) runCatching { request(url, "/api/logout", "POST", "{}", tok, fp, 4000) }
        prefs.ampUrl = ""; prefs.ampToken = ""; prefs.ampFingerprint = ""; prefs.ampDevice = ""; prefs.ampStatus = ""
    }

    fun configured(prefs: Prefs) = prefs.ampUrl.isNotBlank() && prefs.ampToken.isNotBlank()

    /** KI-Vorhersage vom Server, oder null (nicht eingerichtet, nicht erreichbar, Fehler). */
    fun forecast(prefs: Prefs, lat: Double, lon: Double): ServerForecast? {
        if (!configured(prefs)) return null
        return try {
            val path = String.format(java.util.Locale.ROOT, "/api/forecast?lat=%.4f&lon=%.4f", lat, lon)
            val (code, text) = request(prefs.ampUrl, path, "GET", null, prefs.ampToken, prefs.ampFingerprint, 20000)
            when (code) {
                200 -> {
                    val j = JSONObject(text)
                    val arr = j.getJSONArray("minutes")
                    val m = FloatArray(arr.length()) { arr.optDouble(it, 0.0).toFloat() }
                    prefs.ampStatus = "Verbunden, letzte Vorhersage ${java.time.LocalTime.now().withNano(0).withSecond(0)}"
                    ServerForecast(m, j.optInt("confidence", 70))
                }
                401 -> { prefs.ampStatus = "Abgemeldet – bitte neu verbinden"; null }
                403 -> { prefs.ampStatus = "Gesperrt vom Server"; null }
                else -> {
                    val m = runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty().take(120)
                    prefs.ampStatus = "Serverfehler $code" + if (m.isNotBlank()) ": $m" else ""
                    null
                }
            }
        } catch (e: Exception) {
            prefs.ampStatus = "Nicht erreichbar (rechne auf dem Handy)"
            null
        }
    }

    // ------------------------------------------------------------------
    private fun normalize(raw: String): String? {
        var s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return null
        if (!s.startsWith("https://") && !s.startsWith("http://")) s = "https://$s"
        if (s.startsWith("http://")) s = "https://" + s.removePrefix("http://")
        val u = runCatching { URL(s) }.getOrNull() ?: return null
        if (u.host.isNullOrBlank()) return null
        val port = if (u.port > 0) u.port else 8780
        return "https://${u.host}:$port"
    }

    private fun deviceName(): String =
        (Build.MODEL ?: "Handy").replace(Regex("[^A-Za-z0-9_-]"), "").ifBlank { "Handy" }.take(24)

    private fun sha256(c: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString(":") { "%02X".format(it) }

    /** Liest beim ersten Verbinden den Fingerabdruck des Server-Zertifikats (Vertrauen beim ersten Mal). */
    private fun fetchFingerprint(base: String): String {
        var seen: String? = null
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) { seen = sha256(chain[0]) }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val c = open(base + "/api/status", tm, 8000)
        try {
            c.responseCode
        } finally { c.disconnect() }
        return seen ?: error("kein Zertifikat")
    }

    private fun pinned(fp: String) = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            if (chain.isEmpty() || !sha256(chain[0]).equals(fp, ignoreCase = true))
                throw java.security.cert.CertificateException("Zertifikat passt nicht zum gespeicherten Fingerabdruck")
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun open(url: String, tm: X509TrustManager, timeout: Int): HttpsURLConnection {
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }
        val c = URL(url).openConnection() as HttpsURLConnection
        c.sslSocketFactory = ctx.socketFactory
        // Das Zertifikat ist per Fingerabdruck festgenagelt, der Name darf daher abweichen (IP-Adressen).
        c.hostnameVerifier = HostnameVerifier { _, _ -> true }
        c.connectTimeout = minOf(timeout, 8000)
        c.readTimeout = timeout
        c.setRequestProperty("User-Agent", "WeatherNow-Android")
        c.setRequestProperty("Accept", "application/json")
        return c
    }

    private fun request(base: String, path: String, method: String, body: String?, token: String?, fp: String, timeout: Int = 10000): Pair<Int, String> {
        val c = open(base + path, pinned(fp), timeout)
        try {
            c.requestMethod = method
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally { c.disconnect() }
    }
}
