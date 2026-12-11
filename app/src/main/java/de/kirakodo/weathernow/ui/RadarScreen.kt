package de.kirakodo.weathernow.ui

import android.graphics.Color as AColor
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.TilesOverlay
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.pow

/** DWD-Niederschlagsradar als WMS-Kacheln (Web-Mercator), eine Quelle pro Zeitpunkt. */
private class DwdRadarSource(private val time: String) : OnlineTileSourceBase(
    "dwd-$time", 3, 12, 256, ".png", arrayOf("https://maps.dwd.de/geoserver/dwd/wms"),
) {
    override fun getTileURLString(index: Long): String {
        val z = MapTileIndex.getZoom(index); val x = MapTileIndex.getX(index); val y = MapTileIndex.getY(index)
        val world = 2 * PI * 6378137.0
        val tile = world / 2.0.pow(z)
        val minX = -world / 2 + x * tile; val maxX = minX + tile
        val maxY = world / 2 - y * tile; val minY = maxY - tile
        return baseUrl + "?SERVICE=WMS&VERSION=1.1.1&REQUEST=GetMap&LAYERS=dwd:Niederschlagsradar&STYLES=" +
            "&SRS=EPSG:3857&BBOX=$minX,$minY,$maxX,$maxY&WIDTH=256&HEIGHT=256&FORMAT=image/png&TRANSPARENT=true&TIME=$time"
    }
}

private val WMS_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:00.000'Z'").withZone(ZoneOffset.UTC)

@Composable
fun RadarScreen(state: UiState) {
    val wn = LocalWn.current
    val ctx = LocalContext.current
    val base = remember { Instant.now().truncatedTo(ChronoUnit.MINUTES).let { it.minusSeconds((it.epochSecond / 60 % 5) * 60) } }
    // Zeitpunkte: -30 Min bis +2 Std. in 5-Minuten-Schritten
    val steps = remember { (-6..24).map { base.plusSeconds(it * 300L) } }
    var idx by remember { mutableIntStateOf(6) }
    var playing by remember { mutableStateOf(false) }

    val map = remember {
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(8.0)
        }
    }
    var overlay by remember { mutableStateOf<TilesOverlay?>(null) }

    LaunchedEffect(wn.dark) {
        map.overlayManager.tilesOverlay.setColorFilter(if (wn.dark) TilesOverlay.INVERT_COLORS else null)
        map.invalidate()
    }
    LaunchedEffect(state.selected?.id) {
        val p = state.selected ?: return@LaunchedEffect
        val gp = GeoPoint(p.lat, p.lon)
        map.controller.setCenter(gp)
        map.overlays.removeAll { it is Marker }
        map.overlays.add(Marker(map).apply { position = gp; title = p.name; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) })
        map.invalidate()
    }
    LaunchedEffect(idx) {
        val src = DwdRadarSource(WMS_TIME.format(steps[idx]))
        val provider = MapTileProviderBasic(ctx, src)
        val o = TilesOverlay(provider, ctx).apply {
            setLoadingBackgroundColor(AColor.TRANSPARENT)
            setLoadingLineColor(AColor.TRANSPARENT)
        }
        overlay?.let { map.overlays.remove(it); it.onDetach(map) }
        map.overlays.add(0, o)
        overlay = o
        map.invalidate()
    }
    LaunchedEffect(playing) {
        while (playing) {
            delay(900)
            idx = (idx + 1) % steps.size
        }
    }
    DisposableEffect(Unit) {
        map.onResume()
        onDispose { map.onPause(); map.onDetach() }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ map }, Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = wn.radius + 8.dp, topEnd = wn.radius + 8.dp))
                .background(wn.bg).padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            val local = HHMM.format(steps[idx])
            val rel = (idx - 6) * 5
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Radar $local Uhr", color = wn.ink, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                Text(if (rel == 0) "jetzt" else if (rel < 0) "$rel Min" else "+$rel Min (Vorhersage)", color = wn.muted, fontSize = 13.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                FilledIconButton(
                    onClick = { playing = !playing },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = wn.accent, contentColor = wn.onAccent),
                    modifier = Modifier.size(44.dp),
                ) {
                    if (playing) Text("❚❚", color = wn.onAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    else Icon(Icons.Filled.PlayArrow, "Abspielen")
                }
                Spacer(Modifier.width(12.dp))
                Slider(
                    value = idx.toFloat(), onValueChange = { playing = false; idx = it.toInt() },
                    valueRange = 0f..(steps.size - 1).toFloat(), steps = steps.size - 2,
                    colors = SliderDefaults.colors(thumbColor = wn.ink, activeTrackColor = wn.ink, inactiveTrackColor = wn.track, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("-30 Min", color = wn.muted, fontSize = 11.sp)
                Text("+1 Std.", color = wn.muted, fontSize = 11.sp)
                Text("+2 Std.", color = wn.muted, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                Legend(wn.r1, "leicht"); Legend(wn.r2, "mäßig"); Legend(wn.r3, "stark")
                Spacer(Modifier.weight(1f))
                Icon(Icons.Filled.LocationOn, null, tint = wn.accent, modifier = Modifier.size(14.dp))
                Text(state.selected?.name ?: "", color = wn.muted, fontSize = 11.sp)
            }
            Text("Radar: Deutscher Wetterdienst · Karte: © OpenStreetMap", color = wn.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun Legend(c: Color, label: String) {
    val wn = LocalWn.current
    Box(Modifier.width(14.dp).height(8.dp).clip(CircleShape).background(c))
    Spacer(Modifier.width(4.dp))
    Text(label, color = wn.muted, fontSize = 11.sp)
    Spacer(Modifier.width(10.dp))
}
