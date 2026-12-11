package de.kirakodo.weathernow.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Wecker für die Regen-Prüfung. WorkManager allein wird von Android im Ruhemodus (Bildschirm aus)
 * oft eine Stunde und länger verschoben – dann kommt der Push zu spät oder gar nicht.
 * setAndAllowWhileIdle läuft auch im Ruhemodus (Android: höchstens etwa alle 9 Min) und braucht keine
 * zusätzliche Berechtigung.
 */
class CheckAlarm : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        CheckWorker.runNow(c, expedited = true)
        schedule(c)
    }

    companion object {
        private const val EVERY_MS = 5 * 60_000L

        fun schedule(c: Context) {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                c, 4242, Intent(c, CheckAlarm::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            runCatching { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + EVERY_MS, pi) }
        }
    }
}
