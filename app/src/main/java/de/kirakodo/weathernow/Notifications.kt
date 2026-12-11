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
    const val CH_WARN = "warn"
    const val CH_LIVE = "live"
    private const val LIVE_ID = 1

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_WARN, "Regen- und Schneewarnungen", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_LIVE, "Live-Status", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
    }

    private fun allowed(c: Context) =
        ContextCompat.checkSelfPermission(c, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            android.os.Build.VERSION.SDK_INT < 33

    private fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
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
