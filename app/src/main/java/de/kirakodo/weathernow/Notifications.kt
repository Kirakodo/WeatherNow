package de.kirakodo.weathernow

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import de.kirakodo.weathernow.data.Forecast
import de.kirakodo.weathernow.data.Place

object Notifications {
    const val CH_WARN = "warn"          // Regen/Schnee beginnt
    const val CH_END = "warn_end"       // endet
    const val CH_HEAVY = "warn_heavy"   // Starkregen
    const val CH_PAUSE = "warn_pause"   // Regenpause
    const val CH_DAILY = "daily"        // Tages-Info
    const val CH_SUN = "sun"            // Sonne kommt raus
    const val CH_STORM = "storm"        // Gewitter in der Nähe
    const val CH_UPDATE = "update"
    const val CH_LIVE = "live"
    private const val LIVE_ID = 1
    private const val GROUP = "wn_warn"
    private const val ACCENT = 0xFF35C8F5.toInt()

    /** Arten von Meldungen (je eigener Android-Kanal: Ton/Vibration einzeln einstellbar). */
    enum class Kind(val channel: String) { START(CH_WARN), END(CH_END), HEAVY(CH_HEAVY), PAUSE(CH_PAUSE), DAILY(CH_DAILY), SUN(CH_SUN), STORM(CH_STORM) }

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_WARN, "Regen/Schnee beginnt", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_END, "Regen/Schnee endet", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_HEAVY, "Starkregen-Warnung", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_PAUSE, "Regenpause", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_SUN, "Sonne kommt raus", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_STORM, "Gewitter in der Nähe", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_DAILY, "Tages-Info am Morgen", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_UPDATE, "App-Update", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_LIVE, "Live-Status", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
    }

    /**
     * Meldung, die auch auf der Smartwatch gut aussieht: kurzer Titel, eine kurze Zeile,
     * Bild mit Minuten-Ring als großes Icon, Countdown bis zum Ereignis, verschwindet von selbst, wenn veraltet.
     */
    fun push(
        c: Context, id: Int, kind: Kind, title: String, shortText: String, longText: String,
        ringText: String, ringProgress: Float, ringColor: Int, eventAtMillis: Long? = null, expireAtMillis: Long? = null,
        placeId: String? = null,
    ) {
        if (!allowed(c)) return
        val storm = kind == Kind.STORM
        val b = NotificationCompat.Builder(c, kind.channel)
            .setSmallIcon(if (storm) R.drawable.ic_storm else R.drawable.ic_stat_rain)
            .setLargeIcon(ringBitmap(ringText, ringProgress, ringColor))
            .setColor(ACCENT)
            .setContentTitle(title)
            .setContentText(shortText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(longText))
            .setContentIntent(openApp(c, placeId, storm))
            .setAutoCancel(true)
            .setGroup(GROUP)
            .setCategory(if (kind == Kind.DAILY) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (kind == Kind.START || kind == Kind.HEAVY || storm) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .extend(
                NotificationCompat.WearableExtender()
                    .setHintContentIntentLaunchesActivity(true)
                    .addAction(NotificationCompat.Action.Builder(R.drawable.ic_stat_rain, "Öffnen", openApp(c, placeId, storm)).build()),
            )
        if (eventAtMillis != null && eventAtMillis > System.currentTimeMillis()) {
            b.setWhen(eventAtMillis).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        }
        if (expireAtMillis != null) b.setTimeoutAfter((expireAtMillis - System.currentTimeMillis()).coerceAtLeast(60_000))
        runCatching { NotificationManagerCompat.from(c).notify(id, b.build()) }
    }

    /** Meldung: neue App-Version, Antippen lädt die APK. */
    fun update(c: Context, version: String) {
        if (!allowed(c)) return
        val dl = PendingIntent.getActivity(
            c, 7,
            Intent(c, MainActivity::class.java).putExtra(MainActivity.EXTRA_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(c, CH_UPDATE)
            .setSmallIcon(R.drawable.ic_stat_rain)
            .setColor(ACCENT)
            .setContentTitle("Update verfügbar: v$version")
            .setContentText("Antippen zum Aktualisieren")
            .setContentIntent(dl)
            .addAction(R.drawable.ic_stat_rain, "Jetzt aktualisieren", dl)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(9, n) }
    }

    /** Kurze Bestätigung nach einem App-Update. */
    fun updated(c: Context, version: String) {
        if (!allowed(c)) return
        val open = PendingIntent.getActivity(c, 8, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CH_UPDATE)
            .setSmallIcon(R.drawable.ic_stat_rain)
            .setColor(ACCENT)
            .setContentTitle("WeatherNow aktualisiert")
            .setContentText("Jetzt Version $version")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(6 * 3600_000L)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(9, n) }
    }

    /** Farbiges Rund-Bild für große Icons (Handy und Uhr): Ring + Zahl. */
    fun ringBitmap(text: String, progress: Float, color: Int): Bitmap {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF0E1622.toInt() }
        cv.drawCircle(size / 2f, size / 2f, size / 2f, bg)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = 16f; strokeCap = Paint.Cap.ROUND }
        val r = RectF(22f, 22f, size - 22f, size - 22f)
        p.alpha = 70; cv.drawArc(r, 0f, 360f, false, p)
        p.alpha = 255; cv.drawArc(r, -90f, 360f * progress.coerceIn(0.03f, 1f), false, p)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = when { text.length <= 2 -> 72f; text.length <= 3 -> 56f; else -> 40f }
        }
        cv.drawText(text, size / 2f, size / 2f - (t.descent() + t.ascent()) / 2f, t)
        return bmp
    }

    fun allowed(c: Context) =
        ContextCompat.checkSelfPermission(c, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            android.os.Build.VERSION.SDK_INT < 33

    /** Öffnet die App; mit placeId gleich auf dem Ort, um den es in der Meldung geht, mit storm auf der Gewitter-Karte. */
    private fun openApp(c: Context, placeId: String? = null, storm: Boolean = false): PendingIntent = PendingIntent.getActivity(
        c, if (storm) "storm_$placeId".hashCode() else placeId?.hashCode() ?: 0,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).apply { if (placeId != null) putExtra(MainActivity.EXTRA_PLACE, placeId); if (storm) putExtra(MainActivity.EXTRA_STORM, true) },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun warn(c: Context, id: Int, title: String, text: String) {
        if (!allowed(c)) return
        val n = NotificationCompat.Builder(c, CH_WARN)
            .setSmallIcon(R.drawable.ic_stat_rain)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(c))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(id, n) }
    }

    /** Dauerhafte Anzeige mit dynamischem Status-Icon (Zahl im Ring). */
    fun live(c: Context, place: Place, f: Forecast) {
        if (!allowed(c)) return
        val (num, unit) = f.bigNumber()
        val icon = IconCompat.createWithBitmap(statusBitmap(num, progress(f)))
        val n = NotificationCompat.Builder(c, CH_LIVE)
            .setSmallIcon(icon)
            .setContentTitle(f.headline())
            .setContentText("${place.name} · ${if (unit == "Min") "$num Min" else "trocken"} · ${f.confidence} % sicher")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp(c))
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(LIVE_ID, n) }
    }

    fun cancelLive(c: Context) = NotificationManagerCompat.from(c).cancel(LIVE_ID)

    private fun progress(f: Forecast): Float {
        val s = f.startMin ?: return 1f
        return if (f.raining) ((f.endMin ?: 120) / 120f) else (1f - s / 120f)
    }

    /** Weißes Icon für die Statusleiste: Ring + Zahl. */
    fun statusBitmap(text: String, progress: Float): Bitmap {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 10f }
        val r = RectF(8f, 8f, size - 8f, size - 8f)
        p.alpha = 90; cv.drawArc(r, 0f, 360f, false, p)
        p.alpha = 255; p.strokeCap = Paint.Cap.ROUND; cv.drawArc(r, -90f, 360f * progress.coerceIn(0.02f, 1f), false, p)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = if (text.length <= 2) 46f else 32f
        }
        cv.drawText(text, size / 2f, size / 2f - (t.descent() + t.ascent()) / 2f, t)
        return bmp
    }
}
