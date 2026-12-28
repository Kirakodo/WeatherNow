package de.kirakodo.weathernow

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.kirakodo.weathernow.data.ThemeMode
import de.kirakodo.weathernow.ui.AppViewModel
import de.kirakodo.weathernow.ui.SplashAnimation
import de.kirakodo.weathernow.ui.WeatherNowRoot
import de.kirakodo.weathernow.ui.WnTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refresh()
        // Einmalig: im Hintergrund ohne Akku-Bremse laufen lassen, damit Push auch bei geschlossener App kommt
        if (!vm.prefs.askedBattery && !Background.unrestricted(this)) {
            vm.prefs.askedBattery = true
            Background.ask(this)
        }
        de.kirakodo.weathernow.work.CheckWorker.runNow(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val wanted = buildList {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissions.launch(wanted.toTypedArray())

        handleUpdateIntent(intent)

        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            val dark = when (state.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            var splash by rememberSaveable { mutableStateOf(savedInstanceState == null) }
            WnTheme(dark) {
                Box(Modifier.fillMaxSize()) {
                    WeatherNowRoot(vm, state)
                    if (splash) SplashAnimation { splash = false }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleUpdateIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        AppUpdater.onResume(this)
        vm.inForeground = true
        vm.checkUpdate(false)   // bei jedem Öffnen (höchstens 1x pro Minute) nach neuer Version sehen
    }

    override fun onPause() {
        AppUpdater.onPause(this)
        vm.inForeground = false
        super.onPause()
    }

    /** Aus der Update-Benachrichtigung geöffnet: Update gleich starten. */
    private fun handleUpdateIntent(i: android.content.Intent?) {
        i?.getStringExtra(EXTRA_PLACE)?.let { id ->
            i.removeExtra(EXTRA_PLACE)
            vm.prefs.places.firstOrNull { it.id == id }?.let { vm.select(it) }
        }
        if (i?.getBooleanExtra(EXTRA_STORM, false) == true) {
            i.removeExtra(EXTRA_STORM)
            vm.openStorm(true)
        }
        if (i?.getBooleanExtra(EXTRA_UPDATE, false) == true) {
            i.removeExtra(EXTRA_UPDATE)
            AppUpdater.start(this)
        }
    }

    companion object {
        const val EXTRA_UPDATE = "wn_update"
        const val EXTRA_PLACE = "wn_place"
        const val EXTRA_STORM = "wn_storm"
    }
}
