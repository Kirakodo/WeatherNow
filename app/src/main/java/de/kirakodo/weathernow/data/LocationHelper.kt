package de.kirakodo.weathernow.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

object LocationHelper {
    fun hasPermission(c: Context) =
        ContextCompat.checkSelfPermission(c, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(c, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun current(c: Context): Location? {
        if (!hasPermission(c)) return null
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = lm.getProviders(true)
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val provider = when {
                LocationManager.FUSED_PROVIDER in providers -> LocationManager.FUSED_PROVIDER
                LocationManager.NETWORK_PROVIDER in providers -> LocationManager.NETWORK_PROVIDER
                LocationManager.GPS_PROVIDER in providers -> LocationManager.GPS_PROVIDER
                else -> null
            }
            if (provider != null) {
                val fresh = withTimeoutOrNull(8000) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        runCatching {
                            lm.getCurrentLocation(provider, null, c.mainExecutor) { loc -> if (cont.isActive) cont.resume(loc) }
                        }.onFailure { if (cont.isActive) cont.resume(null) }
                    }
                }
                if (fresh != null) return fresh
            }
        }
        return last
    }

    /** Aktualisiert "Mein Standort" in den Einstellungen. */
    suspend fun refreshGps(c: Context, prefs: Prefs): Place? {
        val loc = current(c) ?: return null
        val name = withContext(Dispatchers.IO) { reverse(c, loc.latitude, loc.longitude) }
        val gps = prefs.places.first { it.isGps }
        // Adresse nicht ermittelbar: die alte nur behalten, wenn wir noch (fast) dort sind
        val updated = gps.copy(lat = loc.latitude, lon = loc.longitude, subtitle = addressAfterMove(gps, loc.latitude, loc.longitude, name))
        prefs.updatePlace(updated)
        return updated
    }

    /** Neue Adresse, sonst die alte bei weniger als ca. 300 m Abstand, sonst leer (Anzeige „Mein Standort“). */
    internal fun addressAfterMove(old: Place, lat: Double, lon: Double, name: String?): String =
        name?.takeIf { it.isNotBlank() }
            ?: old.subtitle.takeIf { Math.abs(old.lat - lat) < 0.003 && Math.abs(old.lon - lon) < 0.004 }.orEmpty()

    @Suppress("DEPRECATION")
    private fun reverse(c: Context, lat: Double, lon: Double): String? = runCatching {
        Geocoder(c, Locale.GERMANY).getFromLocation(lat, lon, 1)?.firstOrNull()?.let { a ->
            listOfNotNull(a.thoroughfare?.let { t -> a.subThoroughfare?.let { "$t $it" } ?: t }, a.locality).joinToString(", ")
        }
    }.getOrNull()

    /**
     * Adress-Vorschläge beim Tippen: Photon (OpenStreetMap, ohne Schlüssel) versteht auch halbe Eingaben
     * wie "Hauptstr 1 Ber". Bevorzugt Treffer in der Nähe. Fällt bei Fehler auf den Android-Geocoder zurück.
     */
    suspend fun search(c: Context, query: String, nearLat: Double? = null, nearLon: Double? = null): List<Place> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()
        runCatching { photon(q, nearLat, nearLon) }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: geocoder(c, q)
    }

    private fun photon(q: String, lat: Double?, lon: Double?): List<Place> {
        var url = "https://photon.komoot.io/api/?q=" + java.net.URLEncoder.encode(q, "UTF-8") + "&lang=de&limit=8"
        if (lat != null && lon != null) url += "&lat=$lat&lon=$lon&location_bias_scale=0.3"
        val json = org.json.JSONObject(RadarRepository.get(url))
        val f = json.getJSONArray("features")
        val out = ArrayList<Place>()
        for (i in 0 until f.length()) {
            val o = f.getJSONObject(i)
            val pr = o.getJSONObject("properties")
            val co = o.getJSONObject("geometry").getJSONArray("coordinates")
            val plon = co.getDouble(0); val plat = co.getDouble(1)
            fun g(k: String) = pr.optString(k).takeIf { it.isNotBlank() }
            val street = g("street")?.let { st -> g("housenumber")?.let { "$st $it" } ?: st }
            val city = g("city") ?: g("town") ?: g("village") ?: g("county")
            val name = g("name") ?: street ?: city ?: continue
            val place = listOfNotNull(g("postcode"), city).joinToString(" ").ifBlank { null }
            val sub = listOfNotNull(
                street?.takeIf { it != name },
                place?.takeIf { city != name || g("postcode") != null },
                g("state"),
                g("country")?.takeIf { it != "Deutschland" },
            ).distinct().joinToString(", ")
            out.add(Place("p_${"%.5f".format(java.util.Locale.ROOT, plat)}_${"%.5f".format(java.util.Locale.ROOT, plon)}", name, sub, plat, plon, false))
        }
        return out.distinctBy { it.name + "|" + it.subtitle }
    }

    @Suppress("DEPRECATION")
    private fun geocoder(c: Context, query: String): List<Place> =
        runCatching {
            Geocoder(c, Locale.GERMANY).getFromLocationName(query, 8).orEmpty().map { a ->
                val name = a.locality ?: a.subAdminArea ?: a.featureName ?: query
                val sub = listOfNotNull(a.countryName, a.adminArea).joinToString(", ")
                Place("p_${a.latitude}_${a.longitude}", name, sub, a.latitude, a.longitude, false)
            }.distinctBy { it.name + it.subtitle }
        }.getOrDefault(emptyList())
}
