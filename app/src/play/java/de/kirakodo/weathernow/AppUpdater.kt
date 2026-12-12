package de.kirakodo.weathernow

import android.app.Activity
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Play-Store-Version: kein eigener Updater, Updates kommen nur über Google Play. */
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

    fun busy() = false

    /** Öffnet die Store-Seite der App. */
    fun start(a: Activity) {
        runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${a.packageName}"))) }
            .onFailure { runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Store.PLAY_URL))) } }
    }

    fun onPause(a: Activity) {}
    fun onResume(a: Activity) {}
    fun reset() {}
}
