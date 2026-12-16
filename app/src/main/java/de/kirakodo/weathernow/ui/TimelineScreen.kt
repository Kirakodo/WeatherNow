package de.kirakodo.weathernow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kirakodo.weathernow.data.intensityLabel
import de.kirakodo.weathernow.data.intensityLevel
import java.util.Locale

@Composable
fun TimelineScreen(vm: AppViewModel, state: UiState, onPlaces: () -> Unit, onShare: () -> Unit, onSettings: () -> Unit) {
    val wn = LocalWn.current
    val f = state.forecast
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar(vm, state, onPlaces, onShare, onSettings)
        OfflineBanner(state)
        if (f == null) {
            Text(if (state.loading) "Lade Radardaten…" else if (state.offline) "Offline – keine aktuellen Daten" else "Noch keine Daten", color = wn.muted, modifier = Modifier.padding(20.dp))
            return@Column
        }
        val s = f.startMin
        val title = if (s == null) "Kein ${f.kind} bis ${f.timeAt(120)}" else f.endMin?.let { "${f.kind} ${f.timeAt(s)} – ${f.timeAt(it)}" } ?: if (f.raining) "${f.kind} mind. bis ${f.timeAt(120)}" else "${f.kind} ab ${f.timeAt(s)}"
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(title, color = wn.ink, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 36.sp)
            Text(
                "Zeitstrahl · minutengenau · Stand ${f.timeAt(0)} · ${f.confidence} % sicher",
                color = wn.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp),
            )
        }
        WnCard(Modifier.padding(16.dp).fillMaxWidth()) {
            Column {
                Bars(f, Modifier.fillMaxWidth())
                HorizontalDivider(color = wn.track)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(0, 30, 60, 90, 120).forEach { m -> Text(if (m == 0) "Jetzt" else f.timeAt(m), color = wn.muted, fontSize = 12.sp) }
                }
            }
        }
        WnCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), padding = 0.dp) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                // Nur Zeilen zeigen, an denen sich etwas ändert, plus jede halbe Stunde
                var lastLvl = -1
                for (m in 0..120) {
                    val v = f.minutes[m]
                    val lvl = intensityLevel(v, f.threshold)
                    if (lvl == lastLvl && m % 30 != 0) continue
                    lastLvl = lvl
                    if (m > 0) HorizontalDivider(color = wn.track)
                    Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.timeAt(m), color = wn.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.width(56.dp))
                        Box(Modifier.size(12.dp).clip(CircleShape).background(if (f.isSnow && lvl > 0) wn.snow else wn.levels[lvl]))
                        Spacer(Modifier.width(12.dp))
                        Text(if (lvl == 0) "trocken" else "${intensityLabel(v)}er ${f.kind}", color = wn.ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(String.format(Locale.GERMANY, "%.1f mm/h", v), color = wn.muted, fontSize = 13.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
