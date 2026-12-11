package de.kirakodo.weathernow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kirakodo.weathernow.data.LocationHelper
import de.kirakodo.weathernow.data.Place
import kotlinx.coroutines.launch

@Composable
fun PlacesScreen(vm: AppViewModel, state: UiState, onOpen: () -> Unit, onSettings: () -> Unit) {
    val wn = LocalWn.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var editing by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var pickHome by remember { mutableStateOf(false) }
    val homeId = de.kirakodo.weathernow.data.Prefs.HOME_ID
    fun setHome(name: String, sub: String, lat: Double, lon: Double) {
        vm.prefs.setHome(listOf(name, sub).filter { it.isNotBlank() }.joinToString(", "), lat, lon)
        pickHome = false; vm.settingsChanged(true)
    }
    val near = state.selected
    // Vorschläge schon beim Tippen (kurz warten, bis die Eingabe ruht)
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = emptyList(); searching = false; return@LaunchedEffect }
        searching = true
        kotlinx.coroutines.delay(300)
        results = LocationHelper.search(ctx, query, near?.lat, near?.lon)
        searching = false
    }
    val doSearch = { scope.launch { results = LocationHelper.search(ctx, query, near?.lat, near?.lon) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Orte", color = wn.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp).weight(1f))
            IconButton(onClick = { editing = !editing }) { Icon(Icons.Filled.Edit, "Bearbeiten", tint = if (editing) wn.accent else wn.ink) }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Einstellungen", tint = wn.ink) }
        }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(wn.surface).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = wn.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(if (pickHome) "Deine Heimat-Adresse…" else "Ort suchen…", color = if (pickHome) wn.accent else wn.muted, fontSize = 15.sp)
                BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = TextStyle(color = wn.ink, fontSize = 15.sp), cursorBrush = SolidColor(wn.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (searching && results.isEmpty()) Label("Suche …")
        if (!searching && results.isEmpty() && query.trim().length >= 2) Label("Nichts gefunden")
        if (results.isNotEmpty()) {
            Label(if (pickHome) "Antippen = als Zuhause festlegen" else "Vorschläge · antippen zum Hinzufügen")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                results.forEach { r ->
                    PlaceRow(r.name, r.subtitle, null, wn.accent, false, null, onClick = {
                        if (pickHome) { setHome(r.name, r.subtitle, r.lat, r.lon); query = ""; results = emptyList() }
                        else { vm.addPlace(r); query = ""; results = emptyList(); onOpen() }
                    })
                }
            }
        }

        Label("Favoriten · Glocke = Push an/aus")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.places.none { it.id == homeId }) {
                PlaceRow(
                    "Zuhause festlegen", if (pickHome) "Adresse oben eintippen" else "Antippen und Adresse suchen",
                    Place(homeId, "", "", 0.0, 0.0, false), wn.track, false, null,
                    onClick = { pickHome = !pickHome },
                )
            }
            state.places.forEach { p ->
                val f = state.forecasts[p.id]
                val status = f?.headline() ?: "wird geladen…"
                val col = when {
                    f == null -> wn.track
                    f.startMin == null -> wn.dry
                    f.isSnow -> wn.snow
                    f.raining -> wn.r3
                    else -> wn.r2
                }
                PlaceRow(
                    if (p.isGps) "Mein Standort" else p.name,
                    "$status · ${if (p.isGps) p.subtitle else p.subtitle.ifBlank { "" }}",
                    p, col, p.id == state.selected?.id,
                    trailing = {
                        if (editing && !p.isGps) {
                            Row {
                                if (p.id != homeId) IconButton(onClick = { setHome(p.name, p.subtitle, p.lat, p.lon); vm.removePlace(p) }) {
                                    Icon(Icons.Filled.Home, "Als Zuhause festlegen", tint = wn.muted)
                                }
                                IconButton(onClick = { vm.removePlace(p) }) { Icon(Icons.Filled.Delete, "Löschen", tint = wn.muted) }
                            }
                        } else {
                            IconButton(onClick = { vm.toggleNotify(p) }) {
                                Icon(Icons.Filled.Notifications, "Push für ${p.name}", tint = if (p.notify) wn.accent else wn.muted, modifier = Modifier.alpha(if (p.notify) 1f else .5f))
                            }
                        }
                    },
                    onClick = { vm.select(p); onOpen() },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun Label(t: String) {
    val wn = LocalWn.current
    Text(t, color = wn.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp))
}

@Composable
private fun PlaceRow(
    name: String, sub: String, place: Place?, color: androidx.compose.ui.graphics.Color, selected: Boolean,
    trailing: (@Composable () -> Unit)?, onClick: () -> Unit,
) {
    val wn = LocalWn.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(wn.radius)).background(if (selected) wn.surface2 else wn.surface).clickable { onClick() }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(10.dp).height(40.dp).clip(RoundedCornerShape(5.dp)).background(color))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (place?.isGps == true) { Icon(Icons.Filled.LocationOn, null, tint = wn.accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
                if (place?.id == de.kirakodo.weathernow.data.Prefs.HOME_ID) { Icon(Icons.Filled.Home, null, tint = wn.accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
                Text(name, color = wn.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(sub, color = wn.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}
