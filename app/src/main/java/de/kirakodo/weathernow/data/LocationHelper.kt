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
        val updated = gps.copy(lat = loc.latitude, lon = loc.longitude, subtitle = name ?: gps.subtitle)
        prefs.updatePlace(updated)
        return updated
    }

    @Suppress("DEPRECATION")
    private fun reverse(c: Context, lat: Double, lon: Double): String? = runCatching {
        Geocoder(c, Locale.GERMANY).getFromLocation(lat, lon, 1)?.firstOrNull()?.let { a ->
            listOfNotNull(a.thoroughfare?.let { t -> a.subThoroughfare?.let { "$t $it" } ?: t }, a.locality).joinToString(", ")
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    suspend fun search(c: Context, query: String): List<Place> = withContext(Dispatchers.IO) {
        runCatching {
            Geocoder(c, Locale.GERMANY).getFromLocationName(query, 8).orEmpty().map { a ->
                val name = a.locality ?: a.subAdminArea ?: a.featureName ?: query
                val sub = listOfNotNull(a.countryName, a.adminArea).joinToString(", ")
                Place("p_${a.latitude}_${a.longitude}", name, sub, a.latitude, a.longitude, false)
            }.distinctBy { it.name + it.subtitle }
        }.getOrDefault(emptyList())
    }
}
