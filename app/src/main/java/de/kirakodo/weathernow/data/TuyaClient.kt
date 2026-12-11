package de.kirakodo.weathernow.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Eigene Tuya-Wetterstation über die Tuya-Cloud (iot.tuya.com, „Cloud-Projekt“).
 * Liest Temperatur, Luftfeuchte und Regen und gibt sie der Vorhersage am Heimatort mit.
 * Zugangsdaten bleiben nur auf dem Handy.
 */
object TuyaClient {
    val REGIONS = linkedMapOf(
        "eu" to ("Europa" to "https://openapi.tuyaeu.com"),
        "weaz" to ("Westeuropa" to "https://openapi-weaz.tuyaeu.com"),
        "us" to ("Amerika" to "https://openapi.tuyaus.com"),
        "cn" to ("China" to "https://openapi.tuyacn.com"),
        "in" to ("Indien" to "https://openapi.tuyain.com"),
    )

    class Reading(
        val timeMillis: Long,
        val tempC: Double?,
        val humidity: Double?,
        /** Regen gerade in mm/h (direkt gemessen oder aus der Regenmenge berechnet), null = unbekannt */
        val rainMmh: Double?,
        /** Alle Werte zur Anzeige: Code -> Text */
        val raw: List<Pair<String, String>>,
    )

    @Volatile private var token: String? = null
    @Volatile private var tokenUntil = 0L

    private fun sha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun hmac(key: String, s: String): String {
        val m = Mac.getInstance("HmacSHA256"); m.init(SecretKeySpec(key.toByteArray(), "HmacSHA256"))
        return m.doFinal(s.toByteArray()).joinToString("") { "%02X".format(it) }
    }

    private fun call(p: Prefs, path: String, withToken: Boolean): JSONObject {
        val base = REGIONS[p.tuyaRegion]?.second ?: REGIONS.values.first().second
        val t = System.currentTimeMillis().toString()
        val at = if (withToken) token ?: "" else ""
        val stringToSign = "GET\n${sha256("")}\n\n$path"
        val sign = hmac(p.tuyaSecret, p.tuyaClientId + at + t + stringToSign)
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("client_id", p.tuyaClientId)
        c.setRequestProperty("t", t)
        c.setRequestProperty("sign_method", "HMAC-SHA256")
        c.setRequestProperty("sign", sign)
        if (withToken) c.setRequestProperty("access_token", at)
        val body = (if (c.responseCode in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
        c.disconnect()
        val j = runCatching { JSONObject(body) }.getOrElse { throw IllegalStateException("Tuya antwortet nicht (HTTP ${c.responseCode})") }
        if (!j.optBoolean("success")) throw IllegalStateException(friendly(j.optInt("code"), j.optString("msg")))
        return j
    }

    private fun friendly(code: Int, msg: String) = when (code) {
        1004 -> "Zugangsdaten falsch (Access ID/Secret prüfen)"
        1010, 1011 -> "Anmeldung abgelaufen, bitte erneut testen"
        1106 -> "Keine Berechtigung: Gerät im Cloud-Projekt verknüpfen (App-Konto verbinden)"
        2009, 28841105 -> "API nicht freigeschaltet: im Cloud-Projekt „IoT Core“ abonnieren"
        2017, 1109 -> "Gerät nicht gefunden: Geräte-ID prüfen"
        else -> "Tuya-Fehler $code: $msg"
    }

    private fun ensureToken(p: Prefs) {
        if (token != null && System.currentTimeMillis() < tokenUntil) return
        val r = call(p, "/v1.0/token?grant_type=1", false).getJSONObject("result")
        token = r.getString("access_token")
        tokenUntil = System.currentTimeMillis() + (r.optLong("expire_time", 3600) - 120) * 1000
    }

    fun configured(p: Prefs) = p.tuyaClientId.isNotBlank() && p.tuyaSecret.isNotBlank() && p.tuyaDeviceId.isNotBlank()

    /** Liest die Station neu (für „Testen“ und die Vorhersage). Wirft eine verständliche Meldung bei Fehlern. */
    fun read(p: Prefs): Reading {
        ensureToken(p)
        val id = p.tuyaDeviceId.trim()
        val scales = runCatching { specScales(p, id) }.getOrDefault(emptyMap())
        val arr: JSONArray = runCatching { call(p, "/v1.0/iot-03/devices/$id/status", true).getJSONArray("result") }
            .getOrElse { if (it.message?.contains("abgelaufen") == true) { token = null; ensureToken(p) }; call(p, "/v1.0/iot-03/devices/$id/status", true).getJSONArray("result") }
        val values = linkedMapOf<String, Any>()
        for (i in 0 until arr.length()) { val o = arr.getJSONObject(i); values[o.getString("code")] = o.get("value") }

        fun num(code: String): Double? {
            val v = values[code] ?: return null
            val d = (v as? Number)?.toDouble() ?: v.toString().toDoubleOrNull() ?: return null
            val (scale, unit) = scales[code] ?: (0 to "")
            var x = d / 10.0.pow(scale)
            if (unit.contains("F") && code.contains("temp")) x = (x - 32) * 5 / 9
            return x
        }
        fun pick(must: String, prefer: List<String>, avoid: List<String> = emptyList()): String? {
            val c = values.keys.filter { it.contains(must) && avoid.none { a -> it.contains(a) } && num(it) != null }
            return prefer.firstNotNullOfOrNull { pr -> c.firstOrNull { it.contains(pr) } } ?: c.firstOrNull()
        }
        val tempCode = pick("temp", listOf("external", "outdoor", "out", "current"), listOf("unit", "alarm", "max", "min", "feel", "dew"))
        val humCode = pick("humidity", listOf("external", "outdoor", "out", "value"), listOf("alarm", "max", "min"))
        val rateCode = values.keys.firstOrNull { it.contains("rain") && listOf("rate", "1h", "hour", "intensity").any { k -> it.contains(k) } && num(it) != null }
        val totalCode = values.keys.firstOrNull { it.contains("rain") && listOf("total", "24h", "day", "today", "acc").any { k -> it.contains(k) } && num(it) != null }

        val now = System.currentTimeMillis()
        var rain = rateCode?.let { num(it) }
        if (rain == null && totalCode != null) {
            val total = num(totalCode)!!
            val lastT = p.tuyaRainTotalAt
            if (lastT > 0 && now - lastT in 60_000..3_600_000 && total >= p.tuyaRainTotal) {
                rain = (total - p.tuyaRainTotal) / ((now - lastT) / 3_600_000.0)
            }
            p.tuyaRainTotal = total; p.tuyaRainTotalAt = now
        }
        val raw = values.map { (k, v) -> k to (num(k)?.let { "%.1f".format(java.util.Locale.GERMANY, it) } ?: v.toString()) }
        val r = Reading(now, tempCode?.let { num(it) }, humCode?.let { num(it) }, rain, raw)
        p.tuyaLast = JSONObject().put("t", now).put("temp", r.tempC ?: JSONObject.NULL).put("hum", r.humidity ?: JSONObject.NULL)
            .put("rain", r.rainMmh ?: JSONObject.NULL).toString()
        return r
    }

    private fun specScales(p: Prefs, id: String): Map<String, Pair<Int, String>> {
        val st = call(p, "/v1.0/iot-03/devices/$id/specification", true).getJSONObject("result").optJSONArray("status") ?: return emptyMap()
        val m = HashMap<String, Pair<Int, String>>()
        for (i in 0 until st.length()) {
            val o = st.getJSONObject(i)
            val v = runCatching { JSONObject(o.optString("values")) }.getOrNull() ?: continue
            m[o.getString("code")] = v.optInt("scale", 0) to v.optString("unit")
        }
        return m
    }

    /** Für die Vorhersage: Station nur am Heimatort (bis 3 km), höchstens alle 5 Min. neu lesen. */
    fun forPlace(p: Prefs, lat: Double, lon: Double): Reading? {
        if (!configured(p) || !p.tuyaAtHome || !p.hasHome) return null
        if (distanceKm(lat, lon, p.homeLat, p.homeLon) > 3.0) return null
        val cached = runCatching { JSONObject(p.tuyaLast) }.getOrNull()
        if (cached != null && System.currentTimeMillis() - cached.optLong("t") < 5 * 60_000L) {
            fun d(k: String) = cached.optDouble(k).takeIf { !it.isNaN() }
            return Reading(cached.optLong("t"), d("temp"), d("hum"), d("rain"), emptyList())
        }
        return runCatching { read(p) }.getOrNull()
    }

    fun distanceKm(a: Double, b: Double, c: Double, d: Double): Double {
        val r = Math.PI / 180
        val h = sin((c - a) * r / 2).pow(2) + cos(a * r) * cos(c * r) * sin((d - b) * r / 2).pow(2)
        return 2 * 6371 * asin(sqrt(h))
    }

}
