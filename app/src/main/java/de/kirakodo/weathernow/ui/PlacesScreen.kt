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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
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
    var searching by remember { mutableStateOf(false) }
    var pickHome by remember { mutableStateOf(false) }
    /** Ort im Dialog (neu aus der Suche oder zum Bearbeiten) und ob er neu ist */
    var dialog by remember { mutableStateOf<Pair<Place, Boolean>?>(null) }
    val homeId = de.kirakodo.weathernow.data.Prefs.HOME_ID
    val home = state.places.firstOrNull { it.id == homeId }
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
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Einstellungen", tint = wn.ink) }
        }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(wn.surface).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = wn.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(if (pickHome) "Deine Heimat-Adresse…" else "Adresse oder Ort suchen…", color = if (pickHome) wn.accent else wn.muted, fontSize = 15.sp)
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
        if (!searching && results.isEmpty() && query.trim().length >= 2) Label(if (state.offline) "Offline – Ortssuche braucht Internet" else "Nichts gefunden")
        if (results.isNotEmpty()) {
            Label(if (pickHome) "Antippen = als Zuhause speichern" else "Vorschläge · antippen zum Speichern")
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                results.forEach { r ->
                    PlaceRow(r.name, null, r.subtitle, null, wn.accent, false, null, onClick = {
                        val addr = listOf(r.name, r.subtitle).filter { it.isNotBlank() }.joinToString(", ")
                        val existing = vm.existingNear(r)
                        dialog = if (existing != null) existing to false
                        else r.copy(address = addr, notify = true) to true
                        query = ""; results = emptyList()
                    })
                }
            }
        }

        Label("Gespeicherte Orte · Glocke = Push an/aus")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (home == null) {
                PlaceRow(
                    "Zuhause festlegen", null, if (pickHome) "Adresse oben eintippen" else "Antippen und Adresse suchen",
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
                    if (p.isGps) "Mein Standort" else p.name, status, p.addressLine,
                    p, col, p.id == state.selected?.id,
                    trailing = {
                        Row {
                            IconButton(onClick = { vm.toggleNotify(p) }) {
                                Icon(
                                    Icons.Filled.Notifications,
                                    "Push für ${p.name}", tint = if (p.notify) wn.accent else wn.muted, modifier = Modifier.alpha(if (p.notify) 1f else .6f),
                                )
                            }
                            if (!p.isGps) IconButton(onClick = { dialog = p to false }) { Icon(Icons.Filled.Edit, "Bearbeiten", tint = wn.muted) }
                        }
                    },
                    onClick = { vm.select(p); onOpen() },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    dialog?.let { (place, isNew) ->
        PlaceDialog(
            place = place, isNew = isNew, home = home,
            startAsHome = place.id == homeId || (isNew && pickHome),
            onDismiss = { dialog = null },
            onSave = { p, asHome ->
                vm.savePlace(p, asHome)
                dialog = null; pickHome = false
                if (isNew) { vm.select(vm.state.value.places.firstOrNull { it.id == (if (asHome) homeId else p.id) } ?: p); onOpen() }
            },
            onDelete = { vm.removePlace(place); dialog = null },
        )
    }
}

/** Ort speichern oder bearbeiten: eigener Name, Adresse, Push, Zuhause. */
@Composable
private fun PlaceDialog(
    place: Place, isNew: Boolean, home: Place?, startAsHome: Boolean,
    onDismiss: () -> Unit, onSave: (Place, Boolean) -> Unit, onDelete: () -> Unit,
) {
    val wn = LocalWn.current
    var name by remember(place.id) { mutableStateOf(place.name) }
    var notify by remember(place.id) { mutableStateOf(place.notify) }
    var asHome by remember(place.id) { mutableStateOf(startAsHome) }
    var confirmDelete by remember(place.id) { mutableStateOf(false) }
    val otherHome = home?.takeIf { it.id != place.id }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = wn.surface,
        title = { Text(if (isNew) "Ort speichern" else "Ort bearbeiten", color = wn.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                    label = { Text("Eigener Name") }, placeholder = { Text("z. B. Arbeit, Oma, Garten") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = wn.ink, unfocusedTextColor = wn.ink,
                        focusedBorderColor = wn.accent, unfocusedBorderColor = wn.track,
                        focusedLabelColor = wn.accent, unfocusedLabelColor = wn.muted, cursorColor = wn.accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Filled.LocationOn, null, tint = wn.muted, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(place.addressLine.ifBlank { "Keine Adresse" }, color = wn.muted, fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Benachrichtigung", color = wn.ink, fontSize = 15.sp)
                        Text("Push bei Regen/Schnee an diesem Ort", color = wn.muted, fontSize = 12.sp)
                    }
                    WnSwitch(notify) { notify = it }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Mein Zuhause", color = wn.ink, fontSize = 15.sp)
                        Text(
                            if (asHome && otherHome != null) "Ersetzt „${otherHome.name}“ (bleibt als normaler Ort gespeichert)"
                            else "Nur ein Ort kann Zuhause sein",
                            color = if (asHome && otherHome != null) wn.accent else wn.muted, fontSize = 12.sp,
                        )
                    }
                    WnSwitch(asHome) { asHome = it }
                }
                if (!isNew) {
                    TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                        Icon(Icons.Filled.Delete, null, tint = wn.r3, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (confirmDelete) "Wirklich löschen?" else "Ort löschen", color = wn.r3)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val n = name.trim().ifBlank { if (asHome) "Zuhause" else place.addressLine.substringBefore(",").ifBlank { "Ort" } }
                onSave(place.copy(name = n, notify = notify, address = place.addressLine), asHome)
            }) { Text("Speichern", color = wn.accent, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen", color = wn.muted) } },
    )
}

@Composable
private fun Label(t: String) {
    val wn = LocalWn.current
    Text(t, color = wn.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp))
}

@Composable
private fun PlaceRow(
    name: String, status: String?, address: String, place: Place?, color: androidx.compose.ui.graphics.Color, selected: Boolean,
    trailing: (@Composable () -> Unit)?, onClick: () -> Unit,
) {
    val wn = LocalWn.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(wn.radius)).background(if (selected) wn.surface2 else wn.surface).clickable { onClick() }.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(10.dp).height(if (status != null) 56.dp else 40.dp).clip(RoundedCornerShape(5.dp)).background(color))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (place?.isGps == true) { Icon(Icons.Filled.LocationOn, null, tint = wn.accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
                if (place?.id == de.kirakodo.weathernow.data.Prefs.HOME_ID) { Icon(Icons.Filled.Home, null, tint = wn.accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
                Text(name, color = wn.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (status != null) Text(status, color = wn.ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (address.isNotBlank()) Text(address, color = wn.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}
