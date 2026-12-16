package de.kirakodo.weathernow.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/** Ist gerade Internet da? Und Bescheid geben, sobald es wieder da ist. */
object Net {
    fun online(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Ruft onBack auf, wenn wieder ein Netz verfügbar ist. Rückgabe: zum Abmelden aufrufen. */
    fun watch(c: Context, onBack: () -> Unit): () -> Unit {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return {}
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = onBack()
        }
        return try {
            cm.registerDefaultNetworkCallback(cb)
            ({ runCatching { cm.unregisterNetworkCallback(cb) }; Unit })
        } catch (e: Exception) {
            ({})
        }
    }
}
