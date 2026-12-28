package de.kirakodo.weathernow.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Point
import android.graphics.drawable.BitmapDrawable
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.data.RadarArea
import de.kirakodo.weathernow.data.RadarMapRepository
import de.kirakodo.weathernow.data.Storms
import kotlinx.coroutines.delay
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import java.time.Instant
import kotlin.math.abs

/** Esri-Kacheln (ohne API-Schlüssel), Reihenfolge z/y/x. */
private class EsriSource(name: String, service: String, maxZoom: Int) : OnlineTileSourceBase(
    name, 1, maxZoom, 256, "", arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/$service/MapServer/tile/"),
) {
    override fun getTileURLString(index: Long): String =
        baseUrl + "${MapTileIndex.getZoom(index)}/${MapTileIndex.getY(index)}/${MapTileIndex.getX(index)}"
}

private val ESRI_DARK = EsriSource("EsriDarkGray", "Canvas/World_Dark_Gray_Base", 16)
private val ESRI_DARK_LABELS = EsriSource("EsriDarkGrayRef", "Canvas/World_Dark_Gray_Reference", 16)
private val ESRI_LIGHT = EsriSource("EsriLightGray", "Canvas/World_Light_Gray_Base", 16)
private val ESRI_LIGHT_LABELS = EsriSource("EsriLightGrayRef", "Canvas/World_Light_Gray_Reference", 16)
private val ESRI_SAT = EsriSource("EsriSat", "World_Imagery", 18)
private val ESRI_SAT_LABELS = EsriSource("EsriPlaces", "Reference/World_Boundaries_and_Places", 18)
private val ESRI_ROADS = EsriSource("EsriRoads", "Reference/World_Transportation", 18)

private val STYLE_NAMES = listOf("Dunkel", "Satellit", "Hell")

/** Dunkle Karte petrol/nachtblau einfärben, wie im Vorbild. */
private val NIGHT_TINT = ColorMatrixColorFilter(
    ColorMatrix(
        floatArrayOf(
            0.50f, 0f, 0f, 0f, 6f,
            0f, 0.95f, 0f, 0f, 34f,
            0f, 0f, 1.05f, 0f, 50f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

/** Zeichnet das eigene Radarbild verzerrungsfrei zwischen seine 4 Eckpunkte. */
/** Ortsnamen auf der dunklen Karte heller machen (weiß statt grau). */
private val LABEL_BRIGHT = ColorMatrixColorFilter(
    ColorMatrix(
        floatArrayOf(
            1.35f, 0f, 0f, 0f, 20f,
            0f, 1.35f, 0f, 0f, 20f,
            0f, 0f, 1.35f, 0f, 20f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

private class RadarBitmapOverlay : Overlay() {
    var bitmap: Bitmap? = null
    var corners: List<GeoPoint> = emptyList()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val p = Point()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val b = bitmap ?: return
        if (corners.size != 4) return
        val dst = FloatArray(8)
        corners.forEachIndexed { i, g ->
            map.projection.toPixels(g, p)
            dst[i * 2] = p.x.toFloat(); dst[i * 2 + 1] = p.y.toFloat()
        }
        val w = b.width.toFloat(); val h = b.height.toFloat()
        val src = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
        matrix.setPolyToPoly(src, 0, dst, 0, 4)
        c.drawBitmap(b, matrix, paint)
    }
}

private fun dotDrawable(ctx: android.content.Context, color: Int): BitmapDrawable {
    val d = ctx.resources.displayMetrics.density
    val s = (26 * d).toInt()
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = color; p.alpha = 70; c.drawCircle(s / 2f, s / 2f, s / 2f, p)
    p.color = android.graphics.Color.WHITE; p.alpha = 255; c.drawCircle(s / 2f, s / 2f, 7 * d, p)
    p.color = color; c.drawCircle(s / 2f, s / 2f, 5 * d, p)
    return BitmapDrawable(ctx.resources, bmp)
}

/** Kleine Reißzwecke für gespeicherte Orte. */
private fun pinDrawable(ctx: android.content.Context): BitmapDrawable {
    val d = ctx.resources.displayMetrics.density
    val w = (16 * d).toInt(); val h = (24 * d).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = w / 2f; val r = 6 * d
    // Nadel
    p.color = android.graphics.Color.rgb(90, 90, 90); p.strokeWidth = 2 * d; p.strokeCap = Paint.Cap.ROUND
    c.drawLine(cx, r + 4 * d, cx, h - 1.5f * d, p)
    // Kopf mit weißem Rand
    p.style = Paint.Style.FILL
    p.color = android.graphics.Color.WHITE; c.drawCircle(cx, r + 1.5f * d, r + 1.5f * d, p)
    p.color = android.graphics.Color.rgb(232, 64, 90); c.drawCircle(cx, r + 1.5f * d, r, p)
    p.color = android.graphics.Color.argb(150, 255, 255, 255); c.drawCircle(cx - 2 * d, r - 0.5f * d, 1.8f * d, p)
    return BitmapDrawable(ctx.resources, bmp)
}

/** Haus-Symbol für „Zuhause“ (blau umrandet, wenn gerade gewählt). */
private fun houseDrawable(ctx: android.content.Context, selected: Boolean): BitmapDrawable {
    val d = ctx.resources.displayMetrics.density
    val s = (30 * d).toInt()
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val bg = if (selected) android.graphics.Color.rgb(47, 107, 255) else android.graphics.Color.rgb(255, 160, 40)
    // runder Hintergrund mit Spitze nach unten
    val cx = s / 2f; val r = 11 * d
    p.color = android.graphics.Color.WHITE
    c.drawCircle(cx, r + 1.5f * d, r + 1.5f * d, p)
    val tip = android.graphics.Path().apply { moveTo(cx - 5 * d, r * 1.6f); lineTo(cx, s.toFloat() - 0.5f); lineTo(cx + 5 * d, r * 1.6f); close() }
    c.drawPath(tip, p)
    p.color = bg
    c.drawCircle(cx, r + 1.5f * d, r, p)
    // Haus
    p.color = android.graphics.Color.WHITE
    val top = r + 1.5f * d - 6.5f * d
    val roof = android.graphics.Path().apply { moveTo(cx, top); lineTo(cx + 7 * d, top + 6 * d); lineTo(cx - 7 * d, top + 6 * d); close() }
    c.drawPath(roof, p)
    c.drawRect(cx - 4.8f * d, top + 6 * d, cx + 4.8f * d, top + 12.5f * d, p)
    p.color = bg
    c.drawRect(cx - 1.5f * d, top + 8.5f * d, cx + 1.5f * d, top + 12.5f * d, p)
    return BitmapDrawable(ctx.resources, bmp)
}

@Composable
fun RadarScreen(state: UiState, onStormShown: () -> Unit = {}) {
    val wn = LocalWn.current
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var style by remember { mutableIntStateOf(prefs.mapStyle) }
    var area by remember { mutableStateOf<RadarArea?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var idx by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }

    val radar = remember { RadarBitmapOverlay() }
    val labelProvider = remember { org.osmdroid.tileprovider.MapTileProviderBasic(ctx, ESRI_DARK_LABELS) }
    val labels = remember {
        org.osmdroid.views.overlay.TilesOverlay(labelProvider, ctx).apply {
            loadingBackgroundColor = android.graphics.Color.TRANSPARENT
            loadingLineColor = android.graphics.Color.TRANSPARENT
        }
    }
    val roadProvider = remember { org.osmdroid.tileprovider.MapTileProviderBasic(ctx, ESRI_ROADS) }
    val roads = remember {
        org.osmdroid.views.overlay.TilesOverlay(roadProvider, ctx).apply {
            loadingBackgroundColor = android.graphics.Color.TRANSPARENT
            loadingLineColor = android.graphics.Color.TRANSPARENT
        }
    }
    var showInfo by remember { mutableStateOf(false) }

    // Gewitter-Ebene (Knopf „Gewitter“)
    var stormOn by remember { mutableStateOf(prefs.stormMap) }
    var storms by remember { mutableStateOf<Storms.MapData?>(null) }
    var stormError by remember { mutableStateOf<String?>(null) }
    var stormId by remember { mutableStateOf<String?>(null) }
    var stormCard by remember { mutableStateOf(true) } // Info mit dem X ausgeblendet? Antippen eines Gewitters holt sie zurück
    var panelPx by remember { mutableIntStateOf(0) } // Höhe von Info und Regler unten
    var stormFit by remember { mutableStateOf(false) } // nach dem Einschalten einmal passend zoomen
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    val stormArea = remember { StormAreaOverlay().apply { isEnabled = false } }
    val stormCells = remember { StormCellOverlay { stormId = it.id; stormCard = true }.apply { isEnabled = false } }
    val map = remember {
        MapView(ctx).apply {
            setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null) // nur Vorschau: Emulator-Grafik stürzt sonst ab
            setMultiTouchControls(true)
            zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 5.0
            maxZoomLevel = 15.0
            controller.setZoom(8.0)
            overlays.add(roads)
            overlays.add(radar)
            overlays.add(stormArea)
            overlays.add(labels)
            overlays.add(stormCells)
        }
    }

    LaunchedEffect(style) {
        prefs.mapStyle = style
        when (style) {
            1 -> { roads.isEnabled = true; map.setTileSource(ESRI_SAT); map.overlayManager.tilesOverlay.setColorFilter(null); labels.setColorFilter(null); labelProvider.tileSource = ESRI_SAT_LABELS }
            2 -> { roads.isEnabled = false; map.setTileSource(ESRI_LIGHT); map.overlayManager.tilesOverlay.setColorFilter(null); labels.setColorFilter(null); labelProvider.tileSource = ESRI_LIGHT_LABELS }
            else -> { roads.isEnabled = false; map.setTileSource(ESRI_DARK); map.overlayManager.tilesOverlay.setColorFilter(NIGHT_TINT); labels.setColorFilter(LABEL_BRIGHT); labelProvider.tileSource = ESRI_DARK_LABELS }
        }
        map.invalidate()
    }
    // Gespeicherte Orte als Reißzwecke, Zuhause als Haus, gewählter Ort/Standort als blauer Punkt
    LaunchedEffect(state.places, state.selected?.id) {
        map.overlays.removeAll { it is Marker }
        val sel = state.selected
        for (p in state.places) {
            if (p.isGps && p.id != sel?.id) continue
            val home = p.id == de.kirakodo.weathernow.data.Prefs.HOME_ID
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(p.lat, p.lon); title = if (p.isGps) "Mein Standort" else p.name
                snippet = p.addressLine
                when {
                    home -> { icon = houseDrawable(ctx, p.id == sel?.id); setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) }
                    p.id == sel?.id -> { icon = dotDrawable(ctx, android.graphics.Color.rgb(47, 107, 255)); setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER) }
                    else -> { icon = pinDrawable(ctx); setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) }
                }
            })
        }
        map.invalidate()
    }
    // Nur beim Ortswechsel zentrieren: Eine später eintreffende Vorhersage darf den Kartenausschnitt nicht verschieben
    LaunchedEffect(state.selected?.id) {
        state.selected?.let { map.controller.setCenter(GeoPoint(it.lat, it.lon)) }
    }
    LaunchedEffect(state.selected?.id, state.forecast?.isSnow, state.offline) {
        val p = state.selected ?: return@LaunchedEffect
        loadError = null
        android.util.Log.i("WNVorschau", "laden: ${p.id} schnee=${state.forecast?.isSnow} offline=${state.offline}")
        runCatching { RadarMapRepository.load(p.lat, p.lon, state.forecast?.isSnow == true) }
            .onSuccess { a ->
                area = a
                radar.corners = a.corners.map { GeoPoint(it.first, it.second) }
                val now = Instant.now().epochSecond
                idx = a.frames.indices.minByOrNull { abs(a.frames[it].time.epochSecond - now) } ?: 0
                radar.bitmap = a.frames.getOrNull(idx)?.bitmap
                map.invalidate()
            }
            .onFailure { loadError = if (de.kirakodo.weathernow.data.Net.online(ctx)) "Radar konnte nicht geladen werden" else "Offline – noch kein Radar gespeichert" }
    }
    LaunchedEffect(idx, area) {
        radar.bitmap = area?.frames?.getOrNull(idx)?.bitmap
        map.invalidate()
    }
    val here = state.selected
    val near = remember(storms, nowMs, here?.id, here?.lat, here?.lon) {
        val d = storms?.storms
        if (d == null || here == null) emptyList() else Storms.around(d, here.lat, here.lon, nowMs)
    }
    val storm = near.firstOrNull { it.cell.id == stormId } ?: near.firstOrNull()
    // Los geht die Fahrt dort, wo man gerade ist, nicht beim angesehenen Ort
    val target = remember(storm, state.places) {
        val from = state.places.firstOrNull { it.isGps && de.kirakodo.weathernow.data.LocationHelper.hasPermission(ctx) } ?: here
        if (storm == null || from == null) null else Storms.target(storm.cell, from.lat, from.lon, nowMs)
    }
    fun showStorm(a: de.kirakodo.weathernow.data.StormApproach) {
        val p = here ?: return
        val now = System.currentTimeMillis()
        // Ort, Gewitter und seine nächste halbe Stunde in den freien Teil der Karte (unter den Knöpfen, über der Info) legen
        val top = 110 * ctx.resources.displayMetrics.density
        val (zoom, lat, lon) = fitMap(
            listOf(p.lat to p.lon, a.cell.at(now), a.cell.at(now + 1_800_000L)), map.width.toFloat(), map.height.toFloat(), top, panelPx.toFloat(),
        ) ?: return
        map.controller.animateTo(GeoPoint(lat, lon), zoom, 600L)
        android.util.Log.i("WNVorschau", "zeigen: $lat $lon $zoom")
    }
    LaunchedEffect(state.openStorm) {
        if (state.openStorm) { stormId = null; stormOn = true; stormCard = true; stormFit = true; onStormShown() }
    }
    LaunchedEffect(stormOn, state.offline) {
        prefs.stormMap = stormOn
        stormArea.isEnabled = stormOn; stormCells.isEnabled = stormOn
        map.invalidate()
        while (stormOn) {
            try {
                val d = Storms.loadMap()
                val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    d.lightning?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
                }
                storms = d; stormError = null
                stormArea.warnings = d.warnings.orEmpty(); stormArea.lightning = bmp
                stormCells.cells = d.storms.cells
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                stormError = if (de.kirakodo.weathernow.data.Net.online(ctx)) "Gewitterdaten gerade nicht verfügbar" else "Offline – keine Gewitterdaten"
                // Alte Gewitter nicht als aktuell stehen lassen
                if ((storms?.storms?.timeMillis ?: 0L) < System.currentTimeMillis() - 30 * 60_000L) {
                    storms = null; stormCells.cells = emptyList(); stormArea.warnings = emptyList(); stormArea.lightning = null
                }
            }
            nowMs = System.currentTimeMillis()
            map.invalidate()
            delay(60_000)
        }
    }
    LaunchedEffect(storm?.cell?.id, stormFit, storms, here?.id) {
        stormCells.selectedId = storm?.cell?.id
        map.invalidate()
        if (stormFit && storms != null && here != null) {
            delay(300) // erst muss die Info-Karte ihre Höhe haben
            storm?.let { showStorm(it) }
            stormFit = false
        }
    }
    LaunchedEffect(idx, area, storms) {
        // Gewitter zum gezeigten Radarbild verschieben (höchstens 1 Std. voraus)
        val now = System.currentTimeMillis()
        stormCells.showAt = area?.takeIf { !it.cached }?.frames?.getOrNull(idx)?.time?.toEpochMilli()
            ?.takeIf { abs(it - now) > 4 * 60_000L }?.coerceAtMost(now + 3_600_000L)
        map.invalidate()
    }
    LaunchedEffect(playing) {
        while (playing) {
            delay(700)
            val n = area?.frames?.size ?: 0
            if (n > 0) idx = (idx + 1) % n
        }
    }
    DisposableEffect(Unit) {
        map.onResume()
        onDispose { map.onPause(); map.onDetach() }
    }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        AndroidView({ map }, Modifier.fillMaxSize().clipToBounds())

        // Quellen hinter einem kleinen „i“
        Box(
            Modifier.align(Alignment.TopStart).padding(12.dp).size(32.dp).clip(CircleShape)
                .background(wn.bg.copy(alpha = .92f)).clickable { showInfo = !showInfo },
            contentAlignment = Alignment.Center,
        ) { Text("i", color = wn.accent, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic) }
        if (showInfo) {
            Column(
                Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 110.dp)
                    .clip(RoundedCornerShape(10.dp)).background(wn.bg.copy(alpha = .92f))
                    .clickable { showInfo = false }.padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("Radar, Gewitter, Warnungen © DWD", color = wn.muted, fontSize = 10.sp)
                Text("Karte © Esri, HERE, Garmin, OSM", color = wn.muted, fontSize = 10.sp)
            }
        }

        // Österreich/Schweiz: das Kartenbild ist nur das DWD-Radar und reicht nicht überall hin
        val noRadar = state.selected?.let { p ->
            de.kirakodo.weathernow.data.Region.of(p.lat, p.lon) != null && de.kirakodo.weathernow.data.AlpineSources.dwdCover(p.lat, p.lon) < 0.3f
        } == true
        if (noRadar) {
            Text(
                "Das Kartenbild (DWD) reicht nicht bis hierher. „Jetzt“, Zeitstrahl und Push nutzen das Wetter vor Ort und stimmen trotzdem.",
                color = wn.ink, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(start = 12.dp, end = 12.dp, top = 110.dp)
                    .clip(RoundedCornerShape(10.dp)).background(wn.bg.copy(alpha = .92f)).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }

        // Gewitter ein-/ausblenden
        Row(
            Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 60.dp).height(44.dp).clip(RoundedCornerShape(22.dp))
                .background(if (stormOn) wn.accent else wn.bg.copy(alpha = .92f))
                .toggleable(value = stormOn, role = androidx.compose.ui.semantics.Role.Switch) { stormOn = it; stormCard = true; stormFit = it; stormId = null }
                .padding(start = 12.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = if (stormOn) wn.onAccent else wn.ink
            Icon(androidx.compose.ui.res.painterResource(de.kirakodo.weathernow.R.drawable.ic_storm), null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Gewitter", color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }

        // Kartenstil umschalten
        Row(
            Modifier.align(Alignment.TopEnd).padding(12.dp).clip(RoundedCornerShape(22.dp)).background(wn.bg.copy(alpha = .92f)).padding(4.dp),
        ) {
            STYLE_NAMES.forEachIndexed { i, n ->
                val a = i == style
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(if (a) wn.accent else Color.Transparent)
                        .clickable { style = i }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(n, color = if (a) wn.onAccent else wn.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { panelPx = it.height }) {
        if (stormOn && stormCard) {
            StormCard(
                storm, target, near.size, storms?.storms?.timeMillis, stormError,
                incomplete = storms?.let { it.warnings == null || it.lightning == null } == true,
                placeName = here?.name ?: "hier", onShow = { storm?.let { showStorm(it) } }, onHide = { stormCard = false },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = wn.radius + 8.dp, topEnd = wn.radius + 8.dp))
                .background(wn.bg).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        ) {
            val frames = area?.frames.orEmpty()
            val t = frames.getOrNull(idx)?.time
            val relMin = t?.let { ((it.epochSecond - Instant.now().epochSecond) / 60.0).let { m -> Math.round(m / 5.0) * 5 } } ?: 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (t != null) "Radar ${HHMM.format(t)} Uhr" else "Radar", color = wn.ink, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.LocationOn, null, tint = wn.accent, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(state.selected?.name ?: "", color = wn.muted, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                when {
                    loadError != null -> Text(loadError!!, color = wn.muted, fontSize = 13.sp)
                    area == null -> CircularProgressIndicator(color = wn.accent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    area?.cached == true -> Text("Offline · letztes Radar", color = wn.muted, fontSize = 13.sp)
                    else -> Text(if (relMin == 0L) "jetzt" else if (relMin < 0) "$relMin Min" else "+$relMin Min (Vorhersage)", color = wn.muted, fontSize = 13.sp)
                }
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
                    valueRange = 0f..(frames.size - 1).coerceAtLeast(1).toFloat(),
                    colors = SliderDefaults.colors(thumbColor = wn.ink, activeTrackColor = wn.ink, inactiveTrackColor = wn.track),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth().padding(start = 56.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                val n = frames.size
                if (n > 1) for (k in 0..4) {
                    val ft = frames[(k * (n - 1) / 4.0).toInt()].time
                    Text(HHMM.format(ft), color = wn.muted, fontSize = 11.sp)
                }
            }
            if (!stormOn) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Leicht", color = wn.muted, fontSize = 11.sp)
                Text("Mittel", color = wn.muted, fontSize = 11.sp)
                Text("Stark", color = wn.muted, fontSize = 11.sp)
            }
            // Regen-Legende macht bei eingeschalteten Gewittern Platz für die Karte
            if (!stormOn) Box(
                Modifier.padding(top = 4.dp).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(
                        listOf(Color(0xFF8CCBFF), Color(0xFF5FBEFF), Color(0xFF2F8CFF), Color(0xFF1E41CD), Color(0xFF2D1978), Color(0xFF5F0A37)),
                    ),
                ),
            )

        }
        }
    }
}
