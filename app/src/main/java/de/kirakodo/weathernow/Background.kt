package de.kirakodo.weathernow

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/** Damit Prüfung, Push und Update-Hinweis auch bei geschlossener App zuverlässig laufen. */
object Background {
    fun unrestricted(c: Context): Boolean =
        c.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName) == true

    /** Öffnet die Android-Liste „Akku-Optimierung“ (ohne Sonder-Berechtigung): dort WeatherNow auf „Nicht optimieren“. */
    fun ask(c: Context) {
        runCatching { c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { openAppSettings(c) }
    }

    /** Android 11+: „Immer zulassen“ geht nur über die App-Einstellungen. */
    fun openAppSettings(c: Context) {
        runCatching {
            c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
