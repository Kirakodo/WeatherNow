package de.kirakodo.weathernow

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import de.kirakodo.weathernow.data.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * Update direkt in der App: APK laden und über den Android-Installer einspielen.
 * Kein Runterladen im Browser, kein Deinstallieren. Android fragt einmal „Aktualisieren?“
 * (ab Android 12 entfällt die Frage, sobald WeatherNow selbst schon einmal aktualisiert hat).
 */
object AppUpdater {
    sealed class Status {
        object Idle : Status()
        data class Loading(val percent: Int) : Status()
        object Installing : Status()
        object NeedPermission : Status()
        data class Error(val msg: String) : Status()
    }

    private val _status = MutableStateFlow<Status>(Status.Idle)
    val status: StateFlow<Status> = _status
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var waitingForPermission = false

    fun busy() = _status.value is Status.Loading || _status.value is Status.Installing

    fun start(a: Activity) {
        if (busy()) return
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            waitingForPermission = true
            _status.value = Status.NeedPermission
            runCatching {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            }
            return
        }
        waitingForPermission = false
        // Hat der direkte Weg nicht geklappt: geladene Datei über den normalen Android-Installer öffnen
        val cachedApk = java.io.File(java.io.File(a.cacheDir, "update"), "WeatherNow.apk")
        // Alte geladene Datei (z. B. eine zurückgezogene Version) nie wieder anbieten: nur nehmen, wenn sie die neueste ist
        if (cachedApk.exists()) {
            val latest = de.kirakodo.weathernow.data.Prefs(a).latestVersion.removePrefix("v")
            val cachedVer = runCatching { a.packageManager.getPackageArchiveInfo(cachedApk.path, 0)?.versionName }.getOrNull()
            if (cachedVer == null || latest.isBlank() || cachedVer.removePrefix("v") != latest) { cachedApk.delete(); useViewer = false }
        }
        if (useViewer && cachedApk.exists()) {
            useViewer = false
            _status.value = Status.Error("Android-Installer geöffnet: dort „Aktualisieren“ tippen")
            runCatching {
                val uri = androidx.core.content.FileProvider.getUriForFile(a, a.packageName + ".files", cachedApk)
                a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { _status.value = Status.Error("Installer nicht startbar: ${it.message}") }
            return
        }
        _status.value = Status.Loading(0)
        val app = a.applicationContext
        scope.launch {
            runCatching { install(app) }.onFailure {
                _status.value = Status.Error("Update fehlgeschlagen: ${it.message ?: "keine Verbindung"}")
            }
        }
    }

    /** Gerade sichtbare App-Seite (für den automatischen Wechsel zum normalen Installer). */
    @Volatile private var visible: java.lang.ref.WeakReference<Activity>? = null
    @Volatile private var viewerPending = false

    fun onPause(a: Activity) { if (visible?.get() === a) visible = null }

    /** Nach der Rückkehr aus „Unbekannte Apps installieren“ automatisch weitermachen. */
    fun onResume(a: Activity) {
        visible = java.lang.ref.WeakReference(a)
        // Direkte Installation abgebrochen: gleich den normalen Android-Installer mit der geladenen Datei öffnen
        if (viewerPending) { viewerPending = false; start(a); return }
        if (waitingForPermission && Build.VERSION.SDK_INT >= 26) {
            if (a.packageManager.canRequestPackageInstalls()) start(a)
            else { waitingForPermission = false; _status.value = Status.Error("Bitte „Aus dieser Quelle zulassen“ einschalten und erneut tippen.") }
        }
    }

    /** Nach Abbruch/Fehler: beim nächsten Tippen den normalen Installer nehmen. */
    @Volatile private var useViewer = false

    fun reset() { _status.value = Status.Idle }

    private fun open(url: String): HttpURLConnection {
        var u = url
        repeat(6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "WeatherNow-App")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location"); c.disconnect()
                if (loc == null || !loc.startsWith("https://")) throw IllegalStateException("Umleitung ohne https")
                u = loc
            }
            else if (code == 200) return c
            else throw IllegalStateException("HTTP $code")
        }
        throw IllegalStateException("zu viele Weiterleitungen")
    }

    @Suppress("DEPRECATION")
    private fun code(p: android.content.pm.PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

    /** Wie bei Jarvis: erst komplett in den Cache laden, prüfen, dann installieren. */
    private fun install(c: Context) {
        val dir = java.io.File(c.cacheDir, "update").apply { mkdirs() }
        val apk = java.io.File(dir, "WeatherNow.apk")
        val conn = open(UpdateChecker.APK_URL)
        val total = conn.contentLengthLong
        var done = 0L
        try {
            conn.inputStream.use { input ->
                java.io.FileOutputStream(apk).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val p = if (total > 0) (done * 100 / total).toInt() else 0
                        if (p != last) { last = p; _status.value = Status.Loading(p) }
                    }
                }
            }
        } finally { conn.disconnect() }
        if (total > 0 && done != total) throw IllegalStateException("Download unvollständig")

        // Nur installieren, wenn es wirklich WeatherNow und neuer ist
        val pm = c.packageManager
        val neu = pm.getPackageArchiveInfo(apk.path, 0)
        val alt = pm.getPackageInfo(c.packageName, 0)
        if (neu == null || neu.packageName != c.packageName) { apk.delete(); throw IllegalStateException("Datei ist keine WeatherNow-App") }
        if (code(neu) <= code(alt)) { apk.delete(); _status.value = Status.Error("WeatherNow ist schon aktuell"); return }

        _status.value = Status.Installing
        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                java.io.FileInputStream(apk).use { input ->
                    session.openWrite("WeatherNow.apk", 0, apk.length()).use { out ->
                        input.copyTo(out, 64 * 1024)
                        session.fsync(out)
                    }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(c, id, Intent(c, UpdateResultReceiver::class.java), flags)
                session.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    internal fun result(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { c.startActivity(confirm) }
            }
            PackageInstaller.STATUS_SUCCESS -> _status.value = Status.Idle
            else -> {
                // Direkter Weg gescheitert (z. B. vom System abgebrochen): automatisch auf den normalen Installer wechseln
                val code = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
                val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.takeIf { it.isNotBlank() }
                android.util.Log.w("WeatherNow", "Update-Installation: Status $code ${msg ?: ""}")
                useViewer = true
                _status.value = Status.Error(
                    (if (code == PackageInstaller.STATUS_FAILURE_ABORTED) "Nicht installiert (abgebrochen)" else "Installation nicht möglich (Code $code)") +
                        (msg?.let { ": $it" } ?: ""),
                )
                val a = visible?.get()
                if (a != null && !a.isFinishing) a.runOnUiThread { start(a) } else viewerPending = true
            }
        }
    }
}

class UpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = AppUpdater.result(c, i)
}

/** Nach einem Update: Hintergrundprüfung sofort wieder einplanen. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        java.io.File(java.io.File(c.cacheDir, "update"), "WeatherNow.apk").delete()
        de.kirakodo.weathernow.work.CheckWorker.runNow(c)
        Notifications.updated(c, BuildConfigInfo.versionName(c))
    }
}
