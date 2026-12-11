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
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.kirakodo.weathernow.data.ThemeMode
import de.kirakodo.weathernow.ui.AppViewModel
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

        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            val dark = when (state.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            WnTheme(dark) { WeatherNowRoot(vm, state) }
        }
    }
}
