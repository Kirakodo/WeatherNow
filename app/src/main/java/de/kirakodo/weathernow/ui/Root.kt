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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
    var hidden by rememberSaveable { mutableStateOf(false) }
    var legal by rememberSaveable { mutableStateOf<String?>(null) } // offener Rechtstext (aus den Einstellungen)
    val ctx = LocalContext.current
    // Verstecktes Menü: 5x schnell auf das Zahnrad tippen (auch das Zahnrad oben in den Einstellungen zählt)
    val gearTaps = remember { ArrayDeque<Long>() }
    val gear: () -> Unit = {
        val now = System.currentTimeMillis()
        gearTaps.addLast(now)
        while (gearTaps.isNotEmpty() && now - gearTaps.first() > 4000) gearTaps.removeFirst()
        if (gearTaps.size >= 5) { gearTaps.clear(); hidden = true; settings = false } else if (!hidden) settings = true
    }

    val share: () -> Unit = {
        val f = state.forecast
        val p = state.selected
        if (f != null && p != null) {
            val text = buildString {
                append("${p.name}: ${f.headline()}")
                f.startMin?.let { s -> append(f.endMin?.let { " (${f.timeAt(s)} bis ${f.timeAt(it)} Uhr)" } ?: if (f.raining) " (mind. bis ${f.timeAt(120)} Uhr)" else " (ab ${f.timeAt(s)} Uhr)") }
                append(" – WeatherNow")
            }
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Teilen"))
        }
    }

    LaunchedEffect(state.openStorm) {
        if (state.openStorm) { hidden = false; settings = false; legal = null; tab = Tab.RADAR }
    }

    BackHandler(enabled = hidden || settings || tab != Tab.NOW) {
        if (hidden) hidden = false else if (settings && legal != null) legal = null else if (settings) settings = false else tab = Tab.NOW
    }

    Box(Modifier.fillMaxSize().background(wn.bg).statusBarsPadding().navigationBarsPadding()) {
        if (hidden) {
            HiddenSettingsScreen(vm, onBack = { hidden = false })
        } else if (settings) {
            val page = legal
            if (page != null) LegalScreen(page, onOpen = { legal = it }, onBack = { legal = null })
            else SettingsScreen(vm, state, onBack = { settings = false }, onGear = gear, onLegal = { legal = it })
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        Tab.NOW -> NowScreen(vm, state, onPlaces = { tab = Tab.PLACES }, onShare = share, onSettings = gear)
                        Tab.TIMELINE -> TimelineScreen(vm, state, onPlaces = { tab = Tab.PLACES }, onShare = share, onSettings = gear)
                        Tab.RADAR -> RadarScreen(state, onStormShown = { vm.openStorm(false) })
                        Tab.PLACES -> PlacesScreen(vm, state, onOpen = { tab = Tab.NOW }, onSettings = gear)
                    }
                }
                BottomNav(tab, { tab = it })
            }
        }
    }
}
