package de.kirakodo.weathernow.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kirakodo.weathernow.BuildConfigInfo
import de.kirakodo.weathernow.data.ThemeMode

@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState, onBack: () -> Unit) {
    val wn = LocalWn.current
    val p = vm.prefs
    var tick by remember { mutableIntStateOf(0) } // erzwingt Neuzeichnen nach Änderungen
    val ctx = LocalContext.current
    fun changed(recompute: Boolean = false) { tick++; vm.settingsChanged(recompute) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück", tint = wn.ink) }
            Text("Einstellungen", color = wn.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        key(tick) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Section("Darstellung")
                Segmented(listOf(ThemeMode.LIGHT to "Hell", ThemeMode.DARK to "Dunkel", ThemeMode.SYSTEM to "Automatisch"), state.theme) { vm.setTheme(it) }

                Section("Push-Warnungen")
                SwitchRow("Warnungen", "für Orte mit Glocke", p.pushEnabled) { p.pushEnabled = it; changed() }
                HorizontalDivider(color = wn.track)
                Text("Vorwarnzeit", color = wn.ink, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                Segmented(listOf(5 to "5", 10 to "10", 15 to "15", 30 to "30 Min"), p.leadMinutes) { p.leadMinutes = it; changed() }
                Row(Modifier.padding(top = 12.dp)) {}
                SwitchRow("Bei Ende melden", null, p.notifyEnd) { p.notifyEnd = it; changed() }
                SwitchRow("Nieselregen ignorieren", "erst ab 0,5 mm/h melden", p.ignoreDrizzle) { p.ignoreDrizzle = it; changed(true) }
                SwitchRow("Ruhezeit", "22:00 bis 07:00 keine Meldungen", p.quietHours) { p.quietHours = it; changed() }

                Section("Genauigkeit & Anzeige")
                SwitchRow("KI-Verfeinerung", "rechnet auf dem Handy nach, lernt für deinen Ort", p.aiRefine) { p.aiRefine = it; changed(true) }
                SwitchRow("Live-Status in Statusleiste", "Icon mit Minuten bis Regen", p.liveStatus) { p.liveStatus = it; changed(true) }

                Section("Mehr")
                LinkRow("Hilfe & Kontakt") { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Kirakodo/WeatherNow/issues"))) }
                LinkRow("Update-Informationen") { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Kirakodo/WeatherNow/releases"))) }
                LinkRow("Datenquelle: Deutscher Wetterdienst (über Bright Sky)") { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://brightsky.dev"))) }
                Text("Version ${BuildConfigInfo.versionName(ctx)}", color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 16.dp))
            }
        }
    }
}

@Composable
private fun key(k: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

@Composable
private fun Section(t: String) {
    val wn = LocalWn.current
    Text(t.uppercase(), color = wn.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable
private fun SwitchRow(label: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val wn = LocalWn.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = wn.ink, fontSize = 15.sp)
            if (sub != null) Text(sub, color = wn.muted, fontSize = 12.sp)
        }
        WnSwitch(checked, onChange)
    }
}

@Composable
private fun LinkRow(label: String, onClick: () -> Unit) {
    val wn = LocalWn.current
    Row(Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = wn.ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = wn.muted)
    }
}
