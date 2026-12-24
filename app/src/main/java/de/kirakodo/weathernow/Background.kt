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

    /** Fragt Android, WeatherNow von der Akku-Optimierung auszunehmen (ein Dialog, „Zulassen“ tippen). */
    @android.annotation.SuppressLint("BatteryLife")
    fun ask(c: Context) {
        if (Store.APP_STORE) {
            // Store-Version ohne Sonderberechtigung: Liste „Akku-Optimierung“ öffnen, dort WeatherNow auf „Nicht optimieren“
            runCatching { c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        runCatching {
            c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching { c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Standort nur bei offener App erlaubt, obwohl diese Ausgabe ihn auch im Hintergrund nutzen könnte. */
    fun locationOnlyWhileOpen(c: Context): Boolean =
        !Store.APP_STORE && android.os.Build.VERSION.SDK_INT >= 29 &&
            de.kirakodo.weathernow.data.LocationHelper.hasPermission(c) && !backgroundLocation(c)

    /** Öffnet Androids Auswahl „Immer zulassen“; wurde schon gefragt, die App-Einstellungen. */
    fun askBackgroundLocation(c: Context) {
        val prefs = de.kirakodo.weathernow.data.Prefs(c)
        val a = c as? android.app.Activity
        if (a == null || prefs.askedBgLocation || !de.kirakodo.weathernow.data.LocationHelper.hasPermission(c)) { openAppSettings(c); return }
        prefs.askedBgLocation = true
        androidx.core.app.ActivityCompat.requestPermissions(a, arrayOf(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION), 29)
    }

    fun backgroundLocation(c: Context): Boolean = android.os.Build.VERSION.SDK_INT < 29 ||
        androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Android 11+: „Immer zulassen“ geht nur über die App-Einstellungen. */
    fun openAppSettings(c: Context) {
        runCatching {
            c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
