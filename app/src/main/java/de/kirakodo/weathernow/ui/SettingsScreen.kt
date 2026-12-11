package de.kirakodo.weathernow.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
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
import de.kirakodo.weathernow.data.AmpClient
import de.kirakodo.weathernow.data.ThemeMode
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState, onBack: () -> Unit, onGear: () -> Unit = {}) {
    val wn = LocalWn.current
    val p = vm.prefs
    var tick by remember { mutableIntStateOf(0) } // erzwingt Neuzeichnen nach Änderungen
    val ctx = LocalContext.current
    fun changed(recompute: Boolean = false) { tick++; vm.settingsChanged(recompute) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück", tint = wn.ink) }
            Text("Einstellungen", color = wn.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = onGear) { Icon(androidx.compose.material.icons.Icons.Filled.Settings, null, tint = wn.muted) }
        }
        key(tick) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Group("Darstellung") {
                    Segmented(listOf(ThemeMode.LIGHT to "Hell", ThemeMode.DARK to "Dunkel", ThemeMode.SYSTEM to "Automatisch"), state.theme) { vm.setTheme(it) }
                    SwitchRow("Live-Status in der Statusleiste", "Minuten bis Regen als Symbol", p.liveStatus) { p.liveStatus = it; changed(true) }
                }

                Group("Zuhause") { HomeSection(vm) }

                Group("Benachrichtigungen") {
                    SwitchRow("Regen-Warnungen", "für Orte mit Glocke", p.pushEnabled) { p.pushEnabled = it; changed() }
                    if (p.pushEnabled) {
                        Text("Vorwarnzeit", color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                        Segmented(listOf(5 to "5", 10 to "10", 15 to "15", 30 to "30 Min"), p.leadMinutes) { p.leadMinutes = it; changed() }
                        SwitchRow("Beginn", "mit Countdown", p.pushStart) { p.pushStart = it; changed() }
                        SwitchRow("Ende", "wenn es bald trocken wird", p.notifyEnd) { p.notifyEnd = it; changed() }
                        SwitchRow("Starkregen", "ab 5 mm/h", p.pushHeavy) { p.pushHeavy = it; changed() }
                        SwitchRow("Regenpause", "trockene Lücke ab 10 Min", p.pushPause) { p.pushPause = it; changed() }
                        SwitchRow("Nieselregen ignorieren", "erst ab 0,5 mm/h", p.ignoreDrizzle) { p.ignoreDrizzle = it; changed(true) }
                        SwitchRow("Ruhezeit", "22 bis 7 Uhr still", p.quietHours) { p.quietHours = it; changed() }
                    }
                }

                Group("Tages-Info") {
                    SwitchRow("Morgens kurz informieren", "einmal täglich für den gewählten Ort", p.dailySummary) { p.dailySummary = it; changed() }
                    if (p.dailySummary) {
                        Segmented(listOf(6 to "6 Uhr", 7 to "7 Uhr", 8 to "8 Uhr", 9 to "9 Uhr"), p.dailyHour) { p.dailyHour = it; changed() }
                        Row(Modifier.padding(top = 8.dp)) {}
                    }
                }

                Group("Vorhersage") {
                    SwitchRow("KI-Verfeinerung", "genauer für deine Orte", p.aiRefine) { p.aiRefine = it; changed(true) }
                }

                Group("Hintergrund & Töne") {
                    val bgOk = de.kirakodo.weathernow.Background.unrestricted(ctx)
                    LinkRow(if (bgOk) "Hintergrund-Prüfung aktiv ✓" else "Akku-Optimierung ausschalten") {
                        if (!bgOk) de.kirakodo.weathernow.Background.ask(ctx) else de.kirakodo.weathernow.Background.openAppSettings(ctx)
                    }
                    if (!de.kirakodo.weathernow.Background.backgroundLocation(ctx)) {
                        LinkRow("Standort auch bei geschlossener App") { de.kirakodo.weathernow.Background.openAppSettings(ctx) }
                    }
                    LinkRow("Ton & Vibration") {
                        ctx.startActivity(
                            Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName),
                        )
                    }
                    LinkRow("Test-Benachrichtigung senden") { de.kirakodo.weathernow.work.sendTest(ctx) }
                }

                Group("App") {
                    SwitchRow("Bei neuer Version melden", null, p.pushUpdate) { p.pushUpdate = it; changed() }
                    if (state.updateVersion != null) {
                        LinkRow("Jetzt auf v${state.updateVersion} aktualisieren") {
                            (ctx as? android.app.Activity)?.let { de.kirakodo.weathernow.AppUpdater.start(it) }
                        }
                    } else {
                        LinkRow("Nach Update suchen") { vm.checkUpdate(true) }
                    }
                    LinkRow("Neuigkeiten") { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Kirakodo/WeatherNow/releases"))) }
                    LinkRow("Hilfe & Kontakt") { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Kirakodo/WeatherNow/issues"))) }
                }
                Text("WeatherNow ${BuildConfigInfo.versionName(ctx)} · Daten: Deutscher Wetterdienst", color = wn.muted, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/** Gruppe mit Überschrift und Karte. */
@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    val wn = LocalWn.current
    Text(title, color = wn.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp))
    Column(
        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).background(wn.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) { content() }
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
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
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

@Composable
private fun AmpSection(vm: AppViewModel, onChanged: () -> Unit) {
    val wn = LocalWn.current
    val p = vm.prefs
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(AmpClient.configured(p)) }
    var url by remember { mutableStateOf(p.ampUrl) }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = wn.ink, unfocusedTextColor = wn.ink,
        focusedBorderColor = wn.accent, unfocusedBorderColor = wn.track,
        focusedLabelColor = wn.accent, unfocusedLabelColor = wn.muted, cursorColor = wn.accent,
    )

    Section("AMP-Server (optional)")
    Text(
        "Die App rechnet alles selbst. Ein eigener AMP-Server kann zusätzlich eine stärkere KI-Vorhersage liefern. Ist er nicht erreichbar, läuft alles normal weiter.",
        color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp),
    )
    if (connected) {
        Text("Server: ${p.ampUrl}", color = wn.ink, fontSize = 15.sp)
        Text("Gerät: ${p.ampDevice}", color = wn.muted, fontSize = 12.sp)
        Text("Status: ${p.ampStatus.ifBlank { "Verbunden" }}", color = wn.muted, fontSize = 12.sp)
        Text("Zertifikat: ${p.ampFingerprint.take(23)}…", color = wn.muted, fontSize = 12.sp)
        OutlinedButton(
            onClick = {
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { AmpClient.disconnect(p) }
                    busy = false; connected = false; msg = "Getrennt"; onChanged()
                }
            },
            enabled = !busy, modifier = Modifier.padding(top = 10.dp),
        ) { Text("Trennen", color = wn.ink) }
    } else {
        OutlinedTextField(url, { url = it }, label = { Text("Adresse, z. B. https://1.2.3.4:8780") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(key, { key = it }, label = { Text("App-Schlüssel") }, singleLine = true, colors = colors,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Button(
            onClick = {
                busy = true; msg = null
                scope.launch {
                    val err = withContext(Dispatchers.IO) { AmpClient.connect(p, url, key) }
                    busy = false
                    if (err == null) { connected = true; key = ""; msg = "Verbunden"; onChanged() } else msg = err
                }
            },
            enabled = !busy && url.isNotBlank() && key.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = wn.accent),
            modifier = Modifier.padding(top = 10.dp),
        ) { Text(if (busy) "Verbinde …" else "Verbinden", color = wn.onAccent) }
    }
    msg?.let { Text(it, color = wn.ink, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
}

/** Verstecktes Menü (5x aufs Zahnrad): Experten-Einstellungen wie der AMP-Server. */
@Composable
fun HiddenSettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val wn = LocalWn.current
    var tick by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück", tint = wn.ink) }
            Text("Experten-Menü", color = wn.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        key(tick) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                AmpSection(vm) { tick++; vm.settingsChanged(true) }
                TuyaSection(vm) { vm.settingsChanged(true) }
                vm.state.value.forecast?.let { f ->
                    Section("Aktuelle Vorhersage")
                    Text("Quellen: ${f.sources.ifBlank { "–" }}", color = wn.muted, fontSize = 12.sp)
                    Text("Sicherheit: ${f.confidence} % · Schwelle ${"%.2f".format(java.util.Locale.GERMANY, f.threshold)} mm/h", color = wn.muted, fontSize = 12.sp)
                }
                Text("Geöffnet mit 5x Tippen aufs Zahnrad.", color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 16.dp))
            }
        }
    }
}


@Composable
private fun fieldColors(): androidx.compose.material3.TextFieldColors {
    val wn = LocalWn.current
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = wn.ink, unfocusedTextColor = wn.ink,
        focusedBorderColor = wn.accent, unfocusedBorderColor = wn.track,
        focusedLabelColor = wn.accent, unfocusedLabelColor = wn.muted, cursorColor = wn.accent,
    )
}

/** Heimat-Adresse mit Vorschlägen beim Tippen. Dort wird die eigene Wetterstation eingerechnet. */
@Composable
private fun HomeSection(vm: AppViewModel) {
    val wn = LocalWn.current
    val p = vm.prefs
    val ctx = LocalContext.current
    var label by remember { mutableStateOf(p.homeLabel) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(!p.hasHome) }
    var results by remember { mutableStateOf<List<de.kirakodo.weathernow.data.Place>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(query) {
        if (query.trim().length < 3) { results = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(300)
        results = runCatching { de.kirakodo.weathernow.data.LocationHelper.search(ctx, query, p.selectedPlace().lat, p.selectedPlace().lon) }.getOrDefault(emptyList())
    }
    if (!editing && p.hasHome) {
        Text(label, color = wn.ink, fontSize = 15.sp)
        Text("Hier wird deine eigene Wetterstation eingerechnet (falls verbunden).", color = wn.muted, fontSize = 12.sp)
        Row(Modifier.padding(top = 6.dp)) {
            OutlinedButton(onClick = { editing = true; query = "" }) { Text("Ändern", color = wn.ink) }
            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 8.dp))
            OutlinedButton(onClick = {
                p.clearHome(); label = ""; editing = true; vm.settingsChanged(true)
            }) { Text("Entfernen", color = wn.ink) }
        }
    } else {
        Text("Deine Heimat-Adresse (optional). Wird nur auf dem Handy gespeichert.", color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        OutlinedTextField(query, { query = it }, label = { Text("Straße, Hausnummer, Ort") }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
        results.take(5).forEach { r ->
            Column(
                Modifier.fillMaxWidth().clickable {
                    p.setHome(listOf(r.name, r.subtitle).filter { it.isNotBlank() }.joinToString(", "), r.lat, r.lon)
                    label = p.homeLabel; editing = false; results = emptyList(); vm.settingsChanged(true)
                }.padding(vertical = 8.dp),
            ) {
                Text(r.name, color = wn.ink, fontSize = 15.sp)
                if (r.subtitle.isNotBlank()) Text(r.subtitle, color = wn.muted, fontSize = 12.sp)
            }
        }
    }
}

/** Experten-Menü: eigene Tuya-Wetterstation verbinden. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TuyaSection(vm: AppViewModel, onChanged: () -> Unit) {
    val wn = LocalWn.current
    val p = vm.prefs
    val scope = rememberCoroutineScope()
    var region by remember { mutableStateOf(p.tuyaRegion) }
    var id by remember { mutableStateOf(p.tuyaClientId) }
    var secret by remember { mutableStateOf(p.tuyaSecret) }
    var device by remember { mutableStateOf(p.tuyaDeviceId) }
    var atHome by remember { mutableStateOf(p.tuyaAtHome) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var raw by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    Section("Eigene Wetterstation (Tuya)")
    Text(
        "Verbindet deine Tuya-Wetterstation über die Tuya-Cloud. Temperatur und Regen deiner Station fließen dann am Heimatort in die Vorhersage ein.",
        color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp),
    )
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        de.kirakodo.weathernow.data.TuyaClient.REGIONS.forEach { (k, v) ->
            val a = k == region
            Text(
                v.first, color = if (a) wn.onAccent else wn.ink, fontSize = 12.sp, maxLines = 1, softWrap = false,
                modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .background(if (a) wn.accent else wn.surface).clickable { region = k }.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
    OutlinedTextField(id, { id = it }, label = { Text("Access ID / Client ID") }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(secret, { secret = it }, label = { Text("Access Secret") }, singleLine = true, colors = fieldColors(),
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    OutlinedTextField(device, { device = it }, label = { Text("Geräte-ID der Wetterstation") }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("Station gehört zu „Zuhause“", color = wn.ink, fontSize = 15.sp)
            Text(if (p.hasHome) p.homeLabel else "Erst in den Einstellungen die Heimat-Adresse eintragen", color = wn.muted, fontSize = 12.sp)
        }
        WnSwitch(atHome) { atHome = it; p.tuyaAtHome = it; onChanged() }
    }
    Row {
        Button(
            onClick = {
                p.tuyaRegion = region; p.tuyaClientId = id; p.tuyaSecret = secret; p.tuyaDeviceId = device
                busy = true; msg = null
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { de.kirakodo.weathernow.data.TuyaClient.read(p) } }
                    busy = false
                    r.onSuccess { x ->
                        raw = x.raw
                        msg = "Verbunden. " + listOfNotNull(
                            x.tempC?.let { "%.1f °C".format(java.util.Locale.GERMANY, it) },
                            x.humidity?.let { "%.0f %% Luftfeuchte".format(java.util.Locale.GERMANY, it) },
                            x.rainMmh?.let { "Regen %.1f mm/h".format(java.util.Locale.GERMANY, it) },
                        ).joinToString(" · ")
                        onChanged()
                    }.onFailure { msg = it.message ?: "Verbindung fehlgeschlagen" }
                }
            },
            enabled = !busy && id.isNotBlank() && secret.isNotBlank() && device.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = wn.accent),
        ) { Text(if (busy) "Teste …" else "Speichern & testen", color = wn.onAccent) }
        if (de.kirakodo.weathernow.data.TuyaClient.configured(p)) {
            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 8.dp))
            OutlinedButton(onClick = {
                p.tuyaClientId = ""; p.tuyaSecret = ""; p.tuyaDeviceId = ""; p.tuyaLast = ""
                id = ""; secret = ""; device = ""; raw = emptyList(); msg = "Getrennt"; onChanged()
            }) { Text("Trennen", color = wn.ink) }
        }
    }
    msg?.let { Text(it, color = wn.ink, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
    if (raw.isNotEmpty()) {
        Text("Werte der Station:", color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        raw.forEach { (k, v) -> Text("$k: $v", color = wn.muted, fontSize = 11.sp) }
    }
    Text(
        "So bekommst du die Daten: iot.tuya.com → Cloud → Projekt anlegen (Rechenzentrum wie oben) → „Devices“ → „Link App Account“ (QR-Code mit der Tuya/Smart-Life-App scannen) → Access ID, Secret und Geräte-ID abschreiben.",
        color = wn.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp),
    )
}
