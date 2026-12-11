package de.kirakodo.weathernow

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import de.kirakodo.weathernow.data.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Update in der App laden, ohne Browser. Über den Android-Download-Manager, damit WeatherNow
 * KEINE Installations-Berechtigung braucht: genau die hat Play Protect (v0.3.1–v0.3.3) als
 * „schädlich“ eingestuft. Installiert wird mit einem Tipp auf die Download-Benachrichtigung.
 */
object AppUpdater {
    sealed class Status {
        object Idle : Status()
        data class Loading(val percent: Int) : Status()
        object Done : Status()
        data class Error(val msg: String) : Status()
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun busy() = _status.value is Status.Loading

    fun start(a: Activity) {
        if (busy()) return
        if (_status.value == Status.Done) { openDownloads(a); return }
        val dm = a.getSystemService(DownloadManager::class.java)
        val name = "WeatherNow-update-${System.currentTimeMillis() / 1000}.apk"
        val id = runCatching {
            dm.enqueue(
                DownloadManager.Request(Uri.parse(UpdateChecker.APK_URL))
                    .setTitle("WeatherNow-Update")
                    .setDescription("Antippen zum Installieren")
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name),
            )
        }.getOrElse { _status.value = Status.Error("Download nicht möglich"); return }
        _status.value = Status.Loading(0)
        scope.launch {
            while (true) {
                delay(500)
                val c = dm.query(DownloadManager.Query().setFilterById(id)) ?: break
                c.use {
                    if (!it.moveToFirst()) { _status.value = Status.Error("Download abgebrochen"); return@launch }
                    val st = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val done = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    when (st) {
                        DownloadManager.STATUS_SUCCESSFUL -> { _status.value = Status.Done; return@launch }
                        DownloadManager.STATUS_FAILED -> { _status.value = Status.Error("Download fehlgeschlagen"); return@launch }
                        else -> _status.value = Status.Loading(if (total > 0) (done * 100 / total).toInt() else 0)
                    }
                }
            }
        }
    }

    /** Download-Liste öffnen, dort „WeatherNow-update“ antippen. */
    fun openDownloads(a: Activity) {
        runCatching { a.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    @Suppress("UNUSED_PARAMETER")
    fun onResume(a: Activity) = Unit
}

/** Nach einem Update: Hintergrundprüfung sofort wieder einplanen. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        de.kirakodo.weathernow.work.CheckWorker.runNow(c)
    }
}
