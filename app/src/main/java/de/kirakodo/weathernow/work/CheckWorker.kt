package de.kirakodo.weathernow.work

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.kirakodo.weathernow.Notifications
import de.kirakodo.weathernow.data.Forecast
import de.kirakodo.weathernow.data.LocationHelper
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.data.RadarRepository
import de.kirakodo.weathernow.data.intensityLabel
import de.kirakodo.weathernow.widget.RainWidget
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Prüft alle ~5 Minuten die Vorhersage aller Orte mit Glocke und sendet Push bei Beginn/Ende. */
class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val c = applicationContext
        val prefs = Prefs(c)
        runCatching { LocationHelper.refreshGps(c, prefs) }
        val places = prefs.places
        val selected = prefs.selectedPlace()
        val toCheck = (places.filter { it.notify } + selected).distinctBy { it.id }
        for (p in toCheck) {
            val f = runCatching { RadarRepository.forecast(p, prefs) }.getOrNull() ?: continue
            if (p.notify && prefs.pushEnabled && !isQuiet(prefs)) maybeNotify(c, prefs, p.name, f)
            if (p.id == selected.id) {
                if (prefs.liveStatus) Notifications.live(c, p, f) else Notifications.cancelLive(c)
            }
        }
        runCatching { RainWidget().updateAll(c) }
        scheduleNext(c)
        return Result.success()
    }

    private fun isQuiet(prefs: Prefs): Boolean {
        if (!prefs.quietHours) return false
        val h = LocalTime.now().hour
        return h >= 22 || h < 7
    }

    private fun maybeNotify(c: Context, prefs: Prefs, name: String, f: Forecast) {
        val fmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
        val created = Instant.ofEpochMilli(f.createdAtMillis)
        val s = f.startMin
        if (s != null && !f.raining && s <= prefs.leadMinutes) {
            val at = created.plusSeconds(s * 60L)
            val key = "start_${f.placeId}_${at.epochSecond / 900}"
            if (!prefs.wasNotified(key)) {
                prefs.markNotified(key)
                val dur = f.endMin?.let { "dauert ca. ${it - s} Min" } ?: "hält länger an"
                Notifications.warn(
                    c, key.hashCode(),
                    "${f.kind} in $s Minuten",
                    "Ab ${fmt.format(at)} ${intensityLabel(f.peakMmh)}er ${f.kind} in $name, $dur. (${f.confidence} % sicher)",
                )
            }
        }
        val e = f.endMin
        if (prefs.notifyEnd && f.raining && e != null && e <= 10) {
            val at = created.plusSeconds(e * 60L)
            val key = "end_${f.placeId}_${at.epochSecond / 900}"
            if (!prefs.wasNotified(key)) {
                prefs.markNotified(key)
                Notifications.warn(c, key.hashCode(), "${f.kind} endet in $e Minuten", "Ab ${fmt.format(at)} trocken in $name.")
            }
        }
    }

    companion object {
        private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(c: Context) {
            val wm = WorkManager.getInstance(c)
            wm.enqueueUniquePeriodicWork(
                "wn_periodic", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES).setConstraints(net).build(),
            )
            scheduleNext(c)
        }

        fun scheduleNext(c: Context) {
            WorkManager.getInstance(c).enqueueUniqueWork(
                "wn_next", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<CheckWorker>().setInitialDelay(5, TimeUnit.MINUTES).setConstraints(net).build(),
            )
        }

        fun runNow(c: Context) {
            WorkManager.getInstance(c).enqueueUniqueWork(
                "wn_now", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<CheckWorker>().setConstraints(net).build(),
            )
        }
    }
}
