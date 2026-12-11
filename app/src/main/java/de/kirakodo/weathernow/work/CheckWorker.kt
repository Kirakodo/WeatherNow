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
import de.kirakodo.weathernow.ui.timeAt
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

private val HM = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
private const val C_RAIN = 0xFF3D8BFF.toInt()
private const val C_SNOW = 0xFFB8C7FF.toInt()
private const val C_HEAVY = 0xFFE0405A.toInt()
private const val C_DRY = 0xFF4CD38A.toInt()

/** Alle Push-Arten an einer Stelle; kurze Texte, damit sie auch auf der Uhr gut lesbar sind. */
fun notifyFor(c: Context, prefs: Prefs, name: String, f: Forecast) {
    val created = Instant.ofEpochMilli(f.createdAtMillis)
    fun at(m: Int) = created.plusSeconds(m * 60L)
    val col = if (f.isSnow) C_SNOW else C_RAIN
    val thr = f.threshold
    val s = f.startMin

    // 1) Beginnt
    if (prefs.pushStart && s != null && !f.raining && s <= prefs.leadMinutes) {
        val key = "start_${f.placeId}_${at(s).epochSecond / 900}"
        if (!prefs.wasNotified(key)) {
            prefs.markNotified(key)
            val dur = f.endMin?.let { "ca. ${it - s} Min" } ?: "länger"
            Notifications.push(
                c, key.hashCode(), Notifications.Kind.START,
                title = "${f.kind} in $s Min",
                shortText = "ab ${HM.format(at(s))} · ${intensityLabel(f.peakMmh)} · $dur",
                longText = "$name: ab ${HM.format(at(s))} ${intensityLabel(f.peakMmh)}er ${f.kind}, dauert $dur" +
                    (f.endMin?.let { " (bis ${HM.format(at(it))})" } ?: "") + ". ${f.confidence} % sicher.",
                ringText = "$s", ringProgress = 1f - s / 60f, ringColor = col,
                eventAtMillis = at(s).toEpochMilli(), expireAtMillis = at(s).plusSeconds(600).toEpochMilli(),
            )
        }
    }

    // 2) Starkregen in der nächsten Stunde
    if (prefs.pushHeavy) {
        val h = (0..60).firstOrNull { f.minutes[it] >= de.kirakodo.weathernow.data.RemoteConfig.heavyThreshold }
        if (h != null) {
            val peak = (h..minOf(120, h + 60)).maxOf { f.minutes[it] }
            val key = "heavy_${f.placeId}_${at(h).epochSecond / 3600}"
            if (!prefs.wasNotified(key)) {
                prefs.markNotified(key)
                val what = if (f.isSnow) "Starker Schnee" else "Starkregen"
                Notifications.push(
                    c, key.hashCode(), Notifications.Kind.HEAVY,
                    title = if (h == 0) "$what jetzt" else "$what in $h Min",
                    shortText = String.format(java.util.Locale.GERMANY, "ab %s · bis %.0f mm/h", HM.format(at(h)), peak),
                    longText = String.format(java.util.Locale.GERMANY, "%s: ab %s %s, bis zu %.0f mm/h. Besser drinnen bleiben. %d %% sicher.", name, HM.format(at(h)), what, peak, f.confidence),
                    ringText = if (h == 0) "!" else "$h", ringProgress = 1f - h / 60f, ringColor = C_HEAVY,
                    eventAtMillis = at(h).toEpochMilli(), expireAtMillis = at(h).plusSeconds(1800).toEpochMilli(),
                )
            }
        }
    }

    // 3) Endet bzw. Pause (wenn es danach innerhalb von 90 Min wieder losgeht)
    val e = f.endMin
    if (f.raining && e != null && e <= 10) {
        val again = (e until minOf(f.minutes.size, e + 90)).firstOrNull { f.minutes[it] >= thr }
        val isPause = again != null && again - e >= 10
        val key = (if (isPause) "pause_" else "end_") + "${f.placeId}_${at(e).epochSecond / 900}"
        if (isPause && prefs.pushPause && !prefs.wasNotified(key)) {
            prefs.markNotified(key)
            Notifications.push(
                c, key.hashCode(), Notifications.Kind.PAUSE,
                title = "Pause in $e Min",
                shortText = "${HM.format(at(e))}–${HM.format(at(again!!))} trocken",
                longText = "$name: ${f.kind}pause von ${HM.format(at(e))} bis ${HM.format(at(again))} (${again - e} Min), danach wieder ${f.kind}.",
                ringText = "${again - e}", ringProgress = (again - e) / 60f, ringColor = C_DRY,
                eventAtMillis = at(e).toEpochMilli(), expireAtMillis = at(again).toEpochMilli(),
            )
        } else if (!isPause && prefs.notifyEnd && !prefs.wasNotified(key)) {
            prefs.markNotified(key)
            Notifications.push(
                c, key.hashCode(), Notifications.Kind.END,
                title = "${f.kind} endet in $e Min",
                shortText = "ab ${HM.format(at(e))} trocken",
                longText = "$name: ab ${HM.format(at(e))} trocken" + if (again == null) ", die nächsten 2 Std. kein ${f.kind} mehr." else ".",
                ringText = "$e", ringProgress = 1f - e / 60f, ringColor = C_DRY,
                eventAtMillis = at(e).toEpochMilli(), expireAtMillis = at(e).plusSeconds(900).toEpochMilli(),
            )
        }
    }
}

/** Einmal am Tag zur eingestellten Stunde: wie wird es die nächsten 2 Stunden? */
fun dailyInfo(c: Context, prefs: Prefs, name: String, f: Forecast) {
    val now = java.time.LocalDateTime.now()
    if (now.hour != prefs.dailyHour) return
    val key = "daily_${now.toLocalDate()}"
    if (prefs.wasNotified(key)) return
    prefs.markNotified(key)
    sendDaily(c, name, f, key.hashCode())
}

fun sendDaily(c: Context, name: String, f: Forecast, id: Int) {
    val s = f.startMin
    val temp = f.temperature?.let { String.format(java.util.Locale.GERMANY, " · %.0f °C", it) } ?: ""
    Notifications.push(
        c, id, Notifications.Kind.DAILY,
        title = if (s == null) "Heute früh trocken" else f.headline(),
        shortText = (if (s == null) "kein ${f.kind} bis ${f.timeAt(120)}" else "ab ${f.timeAt(s)} ${intensityLabel(f.peakMmh)}") + temp,
        longText = "$name: ${f.headline()}$temp. ${f.confidence} % sicher.",
        ringText = if (s == null) "☀" else "$s", ringProgress = if (s == null) 1f else 1f - s / 120f,
        ringColor = if (s == null) C_DRY else if (f.isSnow) C_SNOW else C_RAIN,
        expireAtMillis = System.currentTimeMillis() + 3 * 3600_000L,
    )
}

/** Beispiel-Meldung zum Ansehen auf Handy und Uhr. */
fun sendTest(c: Context) {
    val now = System.currentTimeMillis()
    val at = Instant.ofEpochMilli(now + 12 * 60_000)
    Notifications.push(
        c, 4711, Notifications.Kind.START,
        title = "Regen in 12 Min",
        shortText = "ab ${HM.format(at)} · leicht · ca. 25 Min",
        longText = "Test: So sieht eine Warnung aus. Ab ${HM.format(at)} leichter Regen, dauert ca. 25 Min. 85 % sicher.",
        ringText = "12", ringProgress = 0.8f, ringColor = C_RAIN, eventAtMillis = at.toEpochMilli(), expireAtMillis = now + 15 * 60_000,
    )
}

/** Prüft alle ~5 Minuten die Vorhersage aller Orte mit Glocke und sendet Push bei Beginn/Ende. */
class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val c = applicationContext
        val prefs = Prefs(c)
        runCatching { LocationHelper.refreshGps(c, prefs) }
        val places = prefs.places
        val selected = prefs.selectedPlace()
        val widgetPlaces = de.kirakodo.weathernow.widget.WidgetConfig.placeIds(c)
        val toCheck = (places.filter { it.notify || it.id in widgetPlaces } + selected).distinctBy { it.id }
        for (p in toCheck) {
            val f = runCatching { RadarRepository.forecast(p, prefs) }.getOrNull() ?: continue
            if (p.notify && prefs.pushEnabled && !isQuiet(prefs)) maybeNotify(c, prefs, p.name, f)
            if (p.id == selected.id) {
                if (prefs.pushEnabled && prefs.dailySummary) dailyInfo(c, prefs, p.name, f)
                if (prefs.liveStatus) Notifications.live(c, p, f) else Notifications.cancelLive(c)
            }
        }
        de.kirakodo.weathernow.widget.Widgets.updateAll(c)
        // Neue App-Version? Einmal pro Version melden.
        runCatching {
            de.kirakodo.weathernow.data.RemoteConfig.refresh(c)
            val u = de.kirakodo.weathernow.data.UpdateChecker.check(c, prefs, maxAgeMs = 15 * 60_000L)
            if (u != null && prefs.pushUpdate && !prefs.wasNotified("update_${u.version}")) {
                prefs.markNotified("update_${u.version}")
                Notifications.update(c, u.version)
            }
        }
        scheduleNext(c)
        return Result.success()
    }

    private fun isQuiet(prefs: Prefs): Boolean {
        if (!prefs.quietHours) return false
        val h = LocalTime.now().hour
        return h >= 22 || h < 7
    }

    private fun maybeNotify(c: Context, prefs: Prefs, name: String, f: Forecast) = notifyFor(c, prefs, name, f)

    companion object {
        private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(c: Context) {
            val wm = WorkManager.getInstance(c)
            wm.enqueueUniquePeriodicWork(
                "wn_periodic", ExistingPeriodicWorkPolicy.UPDATE,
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
