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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import de.kirakodo.weathernow.Notifications
import de.kirakodo.weathernow.data.Forecast
import de.kirakodo.weathernow.data.Geo
import de.kirakodo.weathernow.data.LocationHelper
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.data.RadarRepository
import de.kirakodo.weathernow.data.StormApproach
import de.kirakodo.weathernow.data.Storms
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
private const val C_SUN = 0xFFFFC233.toInt()

/** Alle Push-Arten an einer Stelle; kurze Texte, damit sie auch auf der Uhr gut lesbar sind. */
fun notifyFor(c: Context, prefs: Prefs, name: String, f: Forecast) {
    val created = Instant.ofEpochMilli(f.createdAtMillis)
    fun at(m: Int) = created.plusSeconds(m * 60L)
    val col = if (f.isSnow) C_SNOW else C_RAIN
    val thr = f.threshold
    val s = f.startMin

    // 1) Beginnt bzw. regnet schon. Einmal pro Regen-Ereignis: gemerkt wird pro Ort, ob schon gewarnt wurde.
    //    Zurückgesetzt wird erst, wenn es dort wieder klar trocken ist. So kommt auch dann ein Push, wenn
    //    Android die Prüfung verschoben hat und es beim nächsten Durchlauf schon regnet.
    val alerted = prefs.rainAlerted(f.placeId)
    if (s == null || (!f.raining && s > prefs.leadMinutes + 20)) {
        if (alerted) prefs.setRainAlerted(f.placeId, false)
    } else if (!alerted && (f.raining || s <= prefs.leadMinutes)) {
        prefs.setRainAlerted(f.placeId, true)
        if (prefs.pushStart) {
            val key = "start_${f.placeId}_${System.currentTimeMillis() / 60_000}"
            val dur = f.endMin?.let { "ca. ${it - s} Min" } ?: "länger"
            if (f.raining) {
                Notifications.push(
                    c, "start_${f.placeId}".hashCode(), Notifications.Kind.START,
                    title = "$name: ${f.kind} jetzt",
                    shortText = "${intensityLabel(f.minutes[0])} · " + (f.endMin?.let { "bis ${HM.format(at(it))}" } ?: "hält an"),
                    longText = "$name: Es ${if (f.isSnow) "schneit" else "regnet"} jetzt (${intensityLabel(f.minutes[0])})" +
                        (f.endMin?.let { ", voraussichtlich bis ${HM.format(at(it))}" } ?: ", hält länger an") + ". ${f.confidence} % sicher.",
                    ringText = "0", ringProgress = 1f, ringColor = col,
                    expireAtMillis = (f.endMin?.let { at(it) } ?: created.plusSeconds(3600)).toEpochMilli(), placeId = f.placeId,
                )
            } else {
                Notifications.push(
                    c, "start_${f.placeId}".hashCode(), Notifications.Kind.START,
                    title = "$name: ${f.kind} in $s Min",
                    shortText = "ab ${HM.format(at(s))} · ${intensityLabel(f.peakMmh)} · $dur",
                    longText = "$name: ab ${HM.format(at(s))} ${intensityLabel(f.peakMmh)}er ${f.kind}, dauert $dur" +
                        (f.endMin?.let { " (bis ${HM.format(at(it))})" } ?: "") + ". ${f.confidence} % sicher.",
                    ringText = "$s", ringProgress = 1f - s / 60f, ringColor = col,
                    eventAtMillis = at(s).toEpochMilli(), expireAtMillis = at(s).plusSeconds(600).toEpochMilli(), placeId = f.placeId,
                )
            }
            prefs.markNotified(key)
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
                    title = if (h == 0) "$name: $what jetzt" else "$name: $what in $h Min",
                    shortText = String.format(java.util.Locale.GERMANY, "ab %s · bis %.0f mm/h", HM.format(at(h)), peak),
                    longText = String.format(java.util.Locale.GERMANY, "%s: ab %s %s, bis zu %.0f mm/h. Besser drinnen bleiben. %d %% sicher.", name, HM.format(at(h)), what, peak, f.confidence),
                    ringText = if (h == 0) "!" else "$h", ringProgress = 1f - h / 60f, ringColor = C_HEAVY,
                    eventAtMillis = at(h).toEpochMilli(), expireAtMillis = at(h).plusSeconds(1800).toEpochMilli(), placeId = f.placeId,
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
                title = "$name: Pause in $e Min",
                shortText = "${HM.format(at(e))}–${HM.format(at(again!!))} trocken",
                longText = "$name: ${f.kind}pause von ${HM.format(at(e))} bis ${HM.format(at(again))} (${again - e} Min), danach wieder ${f.kind}.",
                ringText = "${again - e}", ringProgress = (again - e) / 60f, ringColor = C_DRY,
                eventAtMillis = at(e).toEpochMilli(), expireAtMillis = at(again).toEpochMilli(), placeId = f.placeId,
            )
        } else if (!isPause && prefs.notifyEnd && !prefs.wasNotified(key)) {
            prefs.markNotified(key)
            Notifications.push(
                c, key.hashCode(), Notifications.Kind.END,
                title = "$name: ${f.kind} endet in $e Min",
                shortText = "ab ${HM.format(at(e))} trocken",
                longText = "$name: ab ${HM.format(at(e))} trocken" + if (again == null) ", die nächsten 2 Std. kein ${f.kind} mehr." else ".",
                ringText = "$e", ringProgress = 1f - e / 60f, ringColor = C_DRY,
                eventAtMillis = at(e).toEpochMilli(), expireAtMillis = at(e).plusSeconds(900).toEpochMilli(), placeId = f.placeId,
            )
        }
    }
}

/**
 * Sonne kommt raus: einmal pro Wolken-Phase und Ort, etwa 15 Min vorher (Wolken-Vorhersage ist nur
 * auf ca. 15 Min genau). Zurückgesetzt wird, wenn die Sonne länger weg ist (über 1 Std. oder gar nicht).
 */
fun notifySun(c: Context, prefs: Prefs, name: String, f: Forecast) {
    val alerted = prefs.sunAlerted(f.placeId)
    if (f.sunState == 1) return // scheint schon: Merker behalten, damit kurzes Flackern keinen neuen Push auslöst
    val inMin = if (f.sunState == 2) ((f.sunAtMillis - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(0) else null
    if (inMin == null || inMin > 60) { if (alerted) prefs.setSunAlerted(f.placeId, false); return }
    if (alerted || inMin > maxOf(prefs.leadMinutes, 15)) return
    prefs.setSunAlerted(f.placeId, true)
    val at = Instant.ofEpochMilli(f.sunAtMillis)
    Notifications.push(
        c, "sun_${f.placeId}".hashCode(), Notifications.Kind.SUN,
        title = if (inMin <= 2) "$name: Sonne kommt raus" else "$name: Sonne in ca. $inMin Min",
        shortText = "gegen ${HM.format(at)} Uhr",
        longText = "$name: Die Sonne kommt voraussichtlich gegen ${HM.format(at)} Uhr raus (ca. ±15 Min).",
        ringText = "☀", ringProgress = 1f - inMin / 60f, ringColor = C_SUN,
        eventAtMillis = f.sunAtMillis, expireAtMillis = f.sunAtMillis + 30 * 60_000L, placeId = f.placeId,
    )
}

/** Neue Meldung nötig? Nur wenn es schlimmer wird: in der Nähe -> trifft den Ort, normal -> schweres Gewitter. */
internal fun stormStage(a: StormApproach): Int = (if (a.hits) 2 else 1) + (if (a.cell.level >= 3) 2 else 0)

/**
 * Gewitter im Umkreis: eine Meldung pro Gewitterlage und Ort, eine weitere nur bei höherer Stufe.
 * Zurückgesetzt wird, wenn 45 Min lang keines mehr im Umkreis war.
 */
fun notifyStorm(c: Context, prefs: Prefs, placeId: String, name: String, around: List<StormApproach>) {
    val now = System.currentTimeMillis()
    val a = around.filter { it.km <= prefs.stormRadius }.maxWithOrNull(compareBy({ stormStage(it) }, { -it.km }))
    val old = prefs.stormStage(placeId).takeIf { now - prefs.stormSeenAt(placeId) < 45 * 60_000L } ?: 0
    if (a == null) return
    val stage = stormStage(a)
    prefs.setStorm(placeId, maxOf(stage, old), now)
    if (stage <= old) return
    val km = a.km.toInt()
    val over = a.km <= Storms.HIT_KM
    val inMin = a.inMin.takeIf { a.hits && !over && it > 0 }
    val eventAt = inMin?.let { now + it * 60_000L }
    Notifications.push(
        c, "storm_$placeId".hashCode(), Notifications.Kind.STORM,
        title = when { over -> "$name: ${a.cell.label} ganz nah"; inMin != null -> "$name: ${a.cell.label} in ca. $inMin Min"; else -> "$name: ${a.cell.label}, $km km" },
        shortText = "$km km ${Geo.where(a.dir)}" + if (a.cell.speedKmh >= 5) " · zieht nach ${Geo.towards(a.cell.heading)}" else "",
        longText = "${a.cell.label} $km km ${Geo.where(a.dir)} von $name" +
            (if (a.cell.speedKmh >= 5) ", zieht mit ${a.cell.speedKmh.toInt()} km/h nach ${Geo.towards(a.cell.heading)}" else ", zieht kaum") + "." +
            (eventAt?.let { " Kommt gegen ${HM.format(Instant.ofEpochMilli(it))} Uhr an." } ?: "") + " Antippen zeigt die Karte.",
        ringText = inMin?.toString() ?: "⚡", ringProgress = if (inMin != null) 1f - inMin / 60f else 1f,
        ringColor = de.kirakodo.weathernow.ui.stormColor(a.cell.level),
        eventAtMillis = eventAt, expireAtMillis = (eventAt ?: now) + 45 * 60_000L, placeId = placeId,
    )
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
        // nicht doppelt laufen, wenn Wecker und WorkManager kurz hintereinander starten
        if (System.currentTimeMillis() - prefs.lastCheckAt < 60_000L) { scheduleNext(c); return Result.success() }
        prefs.lastCheckAt = System.currentTimeMillis()
        runCatching { LocationHelper.refreshGps(c, prefs) }
        val places = prefs.places
        val selected = prefs.selectedPlace()
        val widgetPlaces = de.kirakodo.weathernow.widget.WidgetConfig.placeIds(c)
        val toCheck = (places.filter { it.notify || it.id in widgetPlaces } + selected).distinctBy { it.id }
        // Alle Orte parallel laden (höchstens 3 gleichzeitig), damit auch viele Orte mit Glocke
        // in jedem Durchlauf geprüft werden; ein Fehler bei einem Ort hält die anderen nicht auf.
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        val results = kotlinx.coroutines.coroutineScope {
            toCheck.map { p ->
                async { gate.withPermit { p to runCatching { RadarRepository.forecast(p, prefs) }.getOrNull() } }
            }.awaitAll()
        }
        val quiet = isQuiet(prefs)
        prefs.lastCheckInfo = "${results.count { it.second != null }}/${results.size} Orte" +
            (if (!prefs.pushEnabled) ", Push aus" else if (quiet) ", Ruhezeit" else "") +
            (if (!Notifications.allowed(c)) ", Mitteilungen nicht erlaubt" else "")
        // Gewitter: eine Abfrage für alle Orte, unabhängig davon, ob die Regen-Vorhersage geladen werden konnte
        if (prefs.pushStorm && !quiet) runCatching {
            val d = Storms.load()
            for (p in places.filter { it.notify }) {
                notifyStorm(c, prefs, p.id, p.name, Storms.around(d, p.lat, p.lon, System.currentTimeMillis()))
            }
        }
        for ((p, f) in results) {
            if (f == null) continue
            prefs.saveForecast(f)
            if (p.notify && prefs.pushEnabled && !quiet) runCatching { notifyFor(c, prefs, p.name, f) }
            if (p.notify && prefs.sunForecast && !quiet) runCatching { notifySun(c, prefs, p.name, f) }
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

    companion object {
        private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(c: Context) {
            val wm = WorkManager.getInstance(c)
            wm.enqueueUniquePeriodicWork(
                "wn_periodic", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES).setConstraints(net).build(),
            )
            // KEEP: Android startet die beendete App oft gerade für diese Prüfung. REPLACE würde sie hier
            // löschen und um weitere 5 Minuten verschieben, bei beendeter App also nie laufen lassen.
            scheduleNext(c, ExistingWorkPolicy.KEEP)
        }

        fun scheduleNext(c: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
            WorkManager.getInstance(c).enqueueUniqueWork(
                "wn_next", policy,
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
