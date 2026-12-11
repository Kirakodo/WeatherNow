package de.kirakodo.weathernow.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import de.kirakodo.weathernow.data.Forecast
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

fun Forecast.timeAt(min: Int): String = HHMM.format(Instant.ofEpochMilli(createdAtMillis).plusSeconds(min * 60L))

@Composable
fun WeatherNowRoot(vm: AppViewModel, state: UiState) {
    val wn = LocalWn.current
    var tab by rememberSaveable { mutableStateOf(Tab.NOW) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current

    val share: () -> Unit = {
        val f = state.forecast
        val p = state.selected
        if (f != null && p != null) {
            val text = buildString {
                append("${p.name}: ${f.headline()}")
                f.startMin?.let { s -> append(" (${f.timeAt(s)} bis ${f.endMin?.let { f.timeAt(it) } ?: "offen"} Uhr)") }
                append(" – WeatherNow")
            }
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Teilen"))
        }
    }

    BackHandler(enabled = settings || tab != Tab.NOW) {
        if (settings) settings = false else tab = Tab.NOW
    }

    Box(Modifier.fillMaxSize().background(wn.bg).statusBarsPadding().navigationBarsPadding()) {
        if (settings) {
            SettingsScreen(vm, state, onBack = { settings = false })
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        Tab.NOW -> NowScreen(vm, state, onPlaces = { tab = Tab.PLACES }, onShare = share, onSettings = { settings = true })
                        Tab.TIMELINE -> TimelineScreen(vm, state, onPlaces = { tab = Tab.PLACES }, onShare = share, onSettings = { settings = true })
                        Tab.RADAR -> RadarScreen(state)
                        Tab.PLACES -> PlacesScreen(vm, state, onOpen = { tab = Tab.NOW }, onSettings = { settings = true })
                    }
                }
                BottomNav(tab, { tab = it })
            }
        }
    }
}
