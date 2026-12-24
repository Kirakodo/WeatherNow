package de.kirakodo.weathernow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kirakodo.weathernow.data.Forecast
import de.kirakodo.weathernow.data.intensityLabel
import java.util.Locale

/** Kopfzeile mit Ort-Wähler: antippen klappt die Liste der Orte auf, Auswahl gilt für alle Seiten. */
@Composable
fun TopBar(vm: AppViewModel, state: UiState, onManage: () -> Unit, onShare: (() -> Unit)?, onSettings: () -> Unit) {
    val wn = LocalWn.current
    var open by remember { mutableStateOf(false) }
    fun label(p: de.kirakodo.weathernow.data.Place) = if (p.isGps) p.subtitle.ifBlank { p.name } else p.name
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).background(wn.surface).clickable { open = true }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.LocationOn, null, tint = wn.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(state.selected?.let { label(it) } ?: "", color = wn.ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, null, tint = wn.muted)
            }
            androidx.compose.material3.DropdownMenu(open, { open = false }, Modifier.background(wn.surface)) {
                state.places.forEach { p ->
                    val sel = p.id == state.selected?.id
                    androidx.compose.material3.DropdownMenuItem(
                        text = {
                            if (p.isGps) {
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Mein Standort", color = if (sel) wn.accent else wn.ink, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "LIVE", color = wn.onAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(wn.accent).padding(horizontal = 6.dp, vertical = 1.dp),
                                        )
                                    }
                                    if (p.subtitle.isNotBlank()) Text(p.subtitle, color = wn.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            } else {
                                Text(p.name, color = if (sel) wn.accent else wn.ink, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        leadingIcon = {
                            Icon(
                                if (p.isGps) Icons.Filled.LocationOn else if (p.id == de.kirakodo.weathernow.data.Prefs.HOME_ID) Icons.Filled.Home else Icons.Filled.Star, null,
                                tint = if (sel) wn.accent else wn.muted,
                            )
                        },
                        trailingIcon = if (sel) ({ Icon(Icons.Filled.Check, null, tint = wn.accent) }) else null,
                        onClick = { open = false; if (!sel) vm.select(p) },
                    )
                }
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text("Orte verwalten …", color = wn.accent) },
                    onClick = { open = false; onManage() },
                )
            }
        }
        if (onShare != null) IconButton(onClick = onShare) { Icon(Icons.Filled.Share, "Teilen", tint = wn.ink) }
        IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Einstellungen", tint = wn.ink) }
    }
}

@Composable
fun NowScreen(vm: AppViewModel, state: UiState, onPlaces: () -> Unit, onShare: () -> Unit, onSettings: () -> Unit) {
    val wn = LocalWn.current
    val f = state.forecast
    val place = state.selected
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar(vm, state, onPlaces, onShare, onSettings)
        UpdateBanner(state)
        NoticeBanner()
        OfflineBanner(state)
        BackgroundLocationBanner(vm)

        RainRing(f, Modifier.padding(top = 8.dp).size(290.dp).align(Alignment.CenterHorizontally)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(56.dp)) {
                when {
                    f == null && state.loading -> CircularProgressIndicator(color = wn.accent)
                    f == null -> Text(if (state.offline) "Offline\nkeine aktuellen Daten" else "Noch keine Daten", color = wn.muted, textAlign = TextAlign.Center)
                    else -> {
                        val (num, unit) = f.bigNumber()
                        Text(f.ringLabel(), color = wn.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                        Row(verticalAlignment = Alignment.Bottom) {
                            val long = num.length >= 4 // z. B. „120+“: kleiner, damit „Min“ nicht umbricht
                            Text(num, color = wn.ink, fontSize = if (long) 46.sp else 60.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                            Text(" $unit", color = wn.ink, fontSize = if (long) 18.sp else 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.padding(bottom = if (long) 8.dp else 10.dp))
                        }
                        val s = f.startMin
                        val e = f.endMin
                        val sub = when {
                            s == null -> "nächste 2 Std."
                            e != null -> "${f.timeAt(s)} bis ${f.timeAt(e)} Uhr"
                            f.raining -> "mind. bis ${f.timeAt(120)} Uhr"
                            else -> "ab ${f.timeAt(s)} Uhr"
                        }
                        Text(sub, color = wn.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    }
                }
            }
        }

        if (f != null) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val s = f.startMin
                InfoCard("Beginn", s?.let { if (f.raining) "jetzt" else f.timeAt(it) } ?: "–", s?.let { intensityLabel(f.minutes[it]) + "er " + f.kind } ?: "trocken")
                InfoCard("Stärkste", f.peakMin?.let { f.timeAt(it) } ?: "–", if (f.peakMmh > 0f) String.format(Locale.GERMANY, "ca. %.1f mm/h", f.peakMmh) else "–")
                InfoCard("Ende", f.endMin?.let { f.timeAt(it) } ?: if (s == null) "–" else "offen", f.endMin?.let { "danach trocken" } ?: "")
            }
            Text(
                "Stand ${HHMM.format(java.time.Instant.ofEpochMilli(f.dataAtMillis))} · ${f.confidence} % sicher" +
                    (if (f.chance >= 0) " · ${f.kind}risiko ${f.chance} %" else "") +
                    (f.temperature?.let { String.format(Locale.GERMANY, " · %.0f °C", it) } ?: ""),
                color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp),
            )
            if (vm.prefs.sunForecast && f.sunState >= 0) {
                WnCard(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("☀", color = androidx.compose.ui.graphics.Color(0xFFFFC233), fontSize = 22.sp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                when (f.sunState) {
                                    1 -> "Die Sonne scheint"
                                    2 -> "Sonne kommt gegen ${HHMM.format(java.time.Instant.ofEpochMilli(f.sunAtMillis))} Uhr raus"
                                    else -> "Keine Sonne in den nächsten 6 Std."
                                },
                                color = wn.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            )
                            Text("Wolken-Vorhersage, ca. ±15 Min", color = wn.muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (f.warning.isNotBlank()) {
                WnCard(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, null, tint = androidx.compose.ui.graphics.Color(0xFFF5A623))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("DWD-Warnung", color = wn.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(f.warning, color = wn.muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        state.error?.let { Text(it, color = wn.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }

        WnCard(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Notifications, null, tint = wn.accent)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Push-Warnung", color = wn.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("${vm.prefs.leadMinutes} Min vorher" + if (vm.prefs.notifyEnd) ", bei Ende" else "", color = wn.muted, fontSize = 12.sp)
                }
                val p = place
                WnSwitch(p?.notify == true && vm.prefs.pushEnabled) { on ->
                    if (p != null && p.notify != on) vm.toggleNotify(p)
                    if (on && !vm.prefs.pushEnabled) { vm.prefs.pushEnabled = true; vm.settingsChanged() }
                }
            }
        }

        if (f != null && vm.prefs.aiRefine) FeedbackCard(vm, state, f)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun FeedbackCard(vm: AppViewModel, state: UiState, f: Forecast) {
    val wn = LocalWn.current
    WnCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
        if (state.feedbackThanks) {
            Text("Danke! So wird WeatherNow immer besser.", color = wn.ink, fontSize = 14.sp)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Regnet oder schneit es gerade bei dir?", color = wn.ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Chip("Ja") { vm.feedback(true) }
                Spacer(Modifier.width(8.dp))
                Chip("Nein") { vm.feedback(false) }
            }
        }
    }
}

@Composable
fun Chip(label: String, onClick: () -> Unit) {
    val wn = LocalWn.current
    Box(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(wn.surface2).clickable { onClick() }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = wn.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
}

/** Hinweis oben, wenn eine neuere Version bei GitHub liegt. */
@Composable
fun UpdateBanner(state: UiState) {
    val v = state.updateVersion ?: return
    val wn = LocalWn.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val st by de.kirakodo.weathernow.AppUpdater.status.collectAsState()
    val sub = when (val s = st) {
        is de.kirakodo.weathernow.AppUpdater.Status.Loading -> "Wird geladen … ${s.percent} %"
        de.kirakodo.weathernow.AppUpdater.Status.Installing -> "Wird installiert …"
        de.kirakodo.weathernow.AppUpdater.Status.NeedPermission -> "Bitte „Aus dieser Quelle zulassen“ einschalten"
        is de.kirakodo.weathernow.AppUpdater.Status.Error -> s.msg + " · erneut tippen"
        else -> "Antippen zum Aktualisieren"
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(wn.accent)
            .clickable { (ctx as? android.app.Activity)?.let { de.kirakodo.weathernow.AppUpdater.start(it) } }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Update verfügbar: v$v", color = wn.onAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(sub, color = wn.onAccent, fontSize = 12.sp)
        }
        if (de.kirakodo.weathernow.AppUpdater.busy()) CircularProgressIndicator(color = wn.onAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
        else Icon(Icons.Filled.ArrowDropDown, null, tint = wn.onAccent)
    }
}

/** Kein Internet: Hinweis, dass mit den zuletzt geladenen Daten weitergezählt wird. */
@Composable
fun OfflineBanner(state: UiState) {
    if (!state.offline && (state.error == null || state.forecast?.stale != true)) return
    val wn = LocalWn.current
    val f = state.forecast
    val title = if (state.offline) "Offline" else "Daten nicht aktuell"
    val sub = if (f != null) "Letzte Daten von ${HHMM.format(java.time.Instant.ofEpochMilli(f.dataAtMillis))} Uhr, die Anzeige zählt weiter. Aktualisiert sich, sobald wieder Internet da ist."
        else "Ohne Internet gibt es noch keine Vorhersage. Aktualisiert sich, sobald wieder Internet da ist."
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(wn.surface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, null, tint = wn.muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = wn.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(sub, color = wn.muted, fontSize = 12.sp)
        }
    }
}

/** Standort nur bei offener App erlaubt: Widget und Push bleiben sonst unterwegs am alten Ort stehen. */
@Composable
fun BackgroundLocationBanner(vm: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var show by remember { mutableStateOf(false) }
    // bei jeder Rückkehr in die App neu prüfen (z. B. aus den Android-Einstellungen)
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        show = !vm.prefs.bgLocationHintOff && de.kirakodo.weathernow.Background.locationOnlyWhileOpen(ctx)
        onPauseOrDispose { }
    }
    if (!show) return
    val wn = LocalWn.current
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(wn.surface)
            .clickable { de.kirakodo.weathernow.Background.askBackgroundLocation(ctx) }
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Standort nur bei offener App", color = wn.ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("Für Widget und Warnungen unterwegs: hier tippen, Standort → „Immer zulassen“.", color = wn.muted, fontSize = 13.sp)
        }
        Text(
            "✕", color = wn.muted, fontSize = 16.sp,
            modifier = Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable { vm.prefs.bgLocationHintOff = true; show = false }.padding(12.dp),
        )
    }
}

/** Hinweis aus den Fern-Einstellungen (config/app.json), wegklickbar. */
@Composable
fun NoticeBanner() {
    val n by de.kirakodo.weathernow.data.RemoteConfig.notice.collectAsState()
    val notice = n ?: return
    val wn = LocalWn.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(wn.surface)
            .clickable(enabled = notice.url != null) {
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(notice.url))) }
            }
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (notice.title.isNotBlank()) Text(notice.title, color = wn.ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(notice.text, color = wn.muted, fontSize = 13.sp)
        }
        Text(
            "✕", color = wn.muted, fontSize = 16.sp,
            modifier = Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable { de.kirakodo.weathernow.data.RemoteConfig.dismissNotice(ctx) }.padding(12.dp),
        )
    }
}
