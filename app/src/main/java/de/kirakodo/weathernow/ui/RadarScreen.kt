package de.kirakodo.weathernow.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.data.RadarArea
import de.kirakodo.weathernow.data.RadarColors
import de.kirakodo.weathernow.data.RadarMapRepository
import de.kirakodo.weathernow.data.Storms
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay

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

/** Dunkle Karte ruhig nachtblau einfärben (wie die App), damit der Regen klar heraussticht. */
private val NIGHT_TINT = ColorMatrixColorFilter(
    ColorMatrix(
        floatArrayOf(
            0.42f, 0f, 0f, 0f, 0f,
            0f, 0.60f, 0f, 0f, 2f,
            0f, 0f, 0.95f, 0f, 8f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

/** Kacheln vergrößern: Esri liefert nur 256 Pixel, auf heutigen Handys wären die Ortsnamen sonst winzig. */
private fun tileScale(ctx: android.content.Context) = (ctx.resources.displayMetrics.density * .6f).coerceIn(1f, 2.2f)
private const val START_ZOOM = 8.4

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

/**
 * Zeichnet das Radar lagerichtig auf die Karte. Zwischen zwei Bildern (alle 5 Min) wandert der Regen entlang
 * seiner Zugbahn: das frühere Bild wird vorgeschoben, das spätere zurück, und beide gehen ineinander über.
 */
private class RadarBitmapOverlay : Overlay() {
    private var area: RadarArea? = null
    private var bitmaps: List<Bitmap> = emptyList()
    private var mesh: List<GeoPoint> = emptyList()
    var atSec = 0.0
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val add = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val p = Point()
    private val n = RadarMapRepository.MESH
    private val base = FloatArray((n + 1) * (n + 1) * 2)
    private val moved = FloatArray(base.size)

    fun set(a: RadarArea, b: List<Bitmap>) { area = a; bitmaps = b; mesh = a.mesh.map { GeoPoint(it.first, it.second) } }

    /** Gitter um [k] mal die Zugbahn verschieben (Pixel des Radarbildes -> Pixel auf dem Schirm). */
    private fun shift(a: RadarArea, flow: FloatArray, k: Float): FloatArray {
        val m = n + 1
        val cw = a.w.toFloat() / n; val ch = a.h.toFloat() / n
        for (r in 0..n) for (c in 0..n) {
            val i = (r * m + c) * 2
            val fx = flow[i] * k / cw; val fy = flow[i + 1] * k / ch
            val cx = (r * m + minOf(c, n - 1)) * 2; val cy = (minOf(r, n - 1) * m + c) * 2
            for (d in 0..1) moved[i + d] = base[i + d] + fx * (base[cx + 2 + d] - base[cx + d]) + fy * (base[cy + 2 * m + d] - base[cy + d])
        }
        return moved
    }

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val a = area ?: return
        if (bitmaps.isEmpty() || mesh.size * 2 != base.size) return
        mesh.forEachIndexed { i, g ->
            map.projection.toPixels(g, p)
            base[i * 2] = p.x.toFloat(); base[i * 2 + 1] = p.y.toFloat()
        }
        val (i, f) = a.at(atSec)
        val flow = a.flows.getOrNull(i)
        if (flow == null || f < .004f || f > .996f) {
            paint.alpha = 255
            c.drawBitmapMesh(bitmaps[if (flow != null && f > .5f) i + 1 else i], n, n, base, 0, null, 0, paint)
            return
        }
        // Eigene Ebene: nur so ergeben beide Anteile zusammen wieder die volle Farbe
        val layer = c.saveLayer(null, null)
        val part = (f * 255).toInt()
        paint.alpha = 255 - part
        c.drawBitmapMesh(bitmaps[i], n, n, shift(a, flow, f), 0, null, 0, paint)
        add.alpha = part
        c.drawBitmapMesh(bitmaps[i + 1], n, n, shift(a, flow, f - 1), 0, null, 0, add)
        c.restoreToCount(layer)
    }
}

/** Zeigt, worauf die Meldung beruht: Ring um den Ort, wenn dort Regen gemeldet ist, und die messende Wetterstation. */
private class ReportOverlay : Overlay() {
    var place: GeoPoint? = null
    var raining = false
    var station: de.kirakodo.weathernow.data.Station? = null
    var bg = 0; var ink = 0; var muted = 0; var accent = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p = Point()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val d = map.resources.displayMetrics.density
        val pl = place
        if (raining && pl != null) {
            map.projection.toPixels(pl, p)
            paint.style = Paint.Style.STROKE
            paint.color = accent; paint.alpha = 60; paint.strokeWidth = 9 * d; c.drawCircle(p.x.toFloat(), p.y.toFloat(), 25 * d, paint)
            paint.alpha = 255; paint.strokeWidth = 2.5f * d; c.drawCircle(p.x.toFloat(), p.y.toFloat(), 25 * d, paint)
        }
        val s = station ?: return
        // Alte Messwerte sagen nichts mehr über jetzt
        if (System.currentTimeMillis() - s.atMillis > 60 * 60_000L) return
        map.projection.toPixels(GeoPoint(s.lat, s.lon), p)
        val x = p.x.toFloat(); val y = p.y.toFloat()
        val wet = s.mm10 > 0f
        val l1 = if (s.name.isBlank()) "Wetterstation" else "Station ${s.name}"
        val l2 = (if (wet) String.format(java.util.Locale.GERMANY, "%.1f mm in 10 Min", s.mm10) else "trocken") + " · " + HHMM.format(Instant.ofEpochMilli(s.atMillis))
        paint.style = Paint.Style.FILL; paint.textSize = 11 * d
        paint.typeface = android.graphics.Typeface.DEFAULT
        val w = maxOf(paint.measureText(l1), paint.measureText(l2)) + 34 * d; val h = 36 * d
        // Schild unter dem Messpunkt, am Rand in den Schirm geschoben
        val left = (x - 15 * d).coerceIn(4 * d, (map.width - w - 4 * d).coerceAtLeast(4 * d)); val top = y + 9 * d
        paint.color = bg; paint.alpha = 240
        c.drawRoundRect(left, top, left + w, top + h, 12 * d, 12 * d, paint)
        paint.color = bg; paint.alpha = 255; c.drawCircle(x, y, 7 * d, paint)
        paint.color = if (wet) accent else muted; c.drawCircle(x, y, 4.5f * d, paint)
        // Tropfen
        val dx = left + 13 * d; val dy = top + h / 2
        c.drawPath(android.graphics.Path().apply {
            moveTo(dx, dy - 9 * d); cubicTo(dx + 9 * d, dy + 1 * d, dx + 6 * d, dy + 8 * d, dx, dy + 8 * d); cubicTo(dx - 6 * d, dy + 8 * d, dx - 9 * d, dy + 1 * d, dx, dy - 9 * d); close()
        }, paint)
        paint.color = ink; c.drawText(l1, left + 26 * d, top + 15 * d, paint)
        paint.color = if (wet) accent else muted; c.drawText(l2, left + 26 * d, top + 29 * d, paint)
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
    var style by remember { mutableIntStateOf(prefs.mapStyle.takeIf { it in 0..2 } ?: if (wn.dark) 0 else 2) }
    var area by remember { mutableStateOf<RadarArea?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var classic by remember { mutableStateOf(prefs.mapClassic) }
    val table = remember(classic, style) { RadarColors.table(classic, lightMap = style == 2) }
    var playing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    // Gezeigter Zeitpunkt, stufenlos: Minuten ab dem Öffnen der Seite. live = läuft mit der Uhr mit
    val openedSec = remember { Instant.now().epochSecond }
    val minute = remember { Animatable(0f) }
    val atSec = { openedSec + minute.value * 60.0 }
    var live by remember { mutableStateOf(true) }
    var nowSec by remember { mutableLongStateOf(openedSec) }
    val scope = rememberCoroutineScope()
    val startSec = area?.frames?.firstOrNull()?.time?.epochSecond ?: openedSec
    val endSec = area?.frames?.lastOrNull()?.time?.epochSecond ?: openedSec
    fun minuteOf(sec: Double) = ((sec.coerceIn(startSec.toDouble(), endSec.toDouble()) - openedSec) / 60).toFloat()

    val radar = remember { RadarBitmapOverlay() }
    val report = remember { ReportOverlay() }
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
            tilesScaleFactor = tileScale(ctx)
            controller.setZoom(START_ZOOM)
            overlays.add(roads)
            overlays.add(radar)
            overlays.add(stormArea)
            overlays.add(labels)
            overlays.add(report)
            overlays.add(stormCells)
        }
    }

    LaunchedEffect(style) {
        when (style) {
            1 -> { roads.isEnabled = true; map.setTileSource(ESRI_SAT); map.overlayManager.tilesOverlay.setColorFilter(null); labels.setColorFilter(null); labelProvider.tileSource = ESRI_SAT_LABELS }
            2 -> { roads.isEnabled = false; map.setTileSource(ESRI_LIGHT); map.overlayManager.tilesOverlay.setColorFilter(null); labels.setColorFilter(null); labelProvider.tileSource = ESRI_LIGHT_LABELS }
            else -> { roads.isEnabled = false; map.setTileSource(ESRI_DARK); map.overlayManager.tilesOverlay.setColorFilter(NIGHT_TINT); labels.setColorFilter(LABEL_BRIGHT); labelProvider.tileSource = ESRI_DARK_LABELS }
        }
        // Noch nicht geladene Kacheln in der Farbe der Karte statt als graues Gitter
        val empty = when (style) { 1 -> 0xFF26302A.toInt(); 2 -> 0xFFE9ECEF.toInt(); else -> 0xFF14213F.toInt() }
        map.overlayManager.tilesOverlay.loadingBackgroundColor = empty
        map.overlayManager.tilesOverlay.loadingLineColor = empty
        map.setBackgroundColor(empty)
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
    val lifecycle = LocalLifecycleOwner.current
    // Was die Meldung sagt, auch auf der Karte zeigen (nur für die Vorhersage dieses Ortes)
    val forecast = state.forecast?.takeIf { it.placeId == state.selected?.id }
    val drizzle = forecast?.station?.confirms == true
    LaunchedEffect(forecast, state.selected, live, wn) {
        report.place = state.selected?.let { GeoPoint(it.lat, it.lon) }
        report.raining = live && forecast?.raining == true
        report.station = forecast?.station
        report.bg = wn.bg.toArgb(); report.ink = wn.ink.toArgb(); report.muted = wn.muted.toArgb(); report.accent = wn.accent.toArgb()
        map.invalidate()
    }
    LaunchedEffect(state.selected?.id, state.offline, drizzle) {
        val p = state.selected ?: return@LaunchedEffect
        loadError = null
        var fresh = false // für diesen Ort schon geladen?
        // Nur solange die Seite sichtbar ist: alle 5 Min neu laden, die gewählte Zeit bleibt dabei stehen
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    val a = RadarMapRepository.load(p.lat, p.lon, drizzle)
                    // Ein späterer Aussetzer soll das geladene Radar nicht durch ein altes ersetzen
                    if (!(fresh && a.cached)) area = a
                    fresh = true; loadError = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!fresh) loadError = if (de.kirakodo.weathernow.data.Net.online(ctx)) "Radar konnte nicht geladen werden" else "Offline – noch kein Radar gespeichert"
                }
                delay(300_000)
            }
        }
    }
    LaunchedEffect(area, table) {
        val a = area?.takeIf { it.frames.isNotEmpty() } ?: return@LaunchedEffect
        val b = withContext(Dispatchers.Default) { a.frames.map { f -> async { RadarColors.bitmap(f, a.w, a.h, table) } }.awaitAll() }
        radar.set(a, b)
        map.invalidate()
    }
    LaunchedEffect(Unit) { while (true) { nowSec = Instant.now().epochSecond; delay(15_000) } }
    LaunchedEffect(area, live, nowSec, playing) {
        val target = minuteOf(if (live) nowSec.toDouble() else atSec())
        if (!playing && target != minute.value) minute.animateTo(target, tween(350))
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
        val top = 76 * ctx.resources.displayMetrics.density
        val (zoom, lat, lon) = fitMap(
            listOf(p.lat to p.lon, a.cell.at(now), a.cell.at(now + 1_800_000L)), map.width.toFloat(), map.height.toFloat(), top, panelPx.toFloat(), org.osmdroid.util.TileSystem.getTileSize().toDouble(),
        ) ?: return
        map.controller.animateTo(GeoPoint(lat, lon), zoom, 600L)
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
    // Karte zur gezeigten Zeit zeichnen, Gewitter wandern mit (höchstens 1 Std. voraus)
    LaunchedEffect(area, storms, live) {
        snapshotFlow { minute.value }.collect {
            val at = atSec()
            radar.atSec = at
            stormCells.showAt = if (live || area?.cached != false) null else (at * 1000).toLong().coerceAtMost(System.currentTimeMillis() + 3_600_000L)
            map.invalidate()
        }
    }
    LaunchedEffect(playing, startSec, endSec) {
        if (!playing || endSec <= startSec) return@LaunchedEffect
        // Gleichmäßig durchlaufen (alles in 12 Sekunden), am Ende kurz stehen bleiben und von vorn
        val last = minuteOf(endSec.toDouble()); val first = minuteOf(startSec.toDouble())
        if (minute.value >= last - .5f) minute.snapTo(first)
        while (true) {
            minute.animateTo(last, tween(((last - minute.value) / (last - first) * 12_000).toInt().coerceAtLeast(1), easing = LinearEasing))
            delay(900)
            minute.snapTo(first)
        }
    }
    DisposableEffect(Unit) {
        map.onResume()
        onDispose { map.onPause(); map.onDetach() }
    }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        AndroidView({ map }, Modifier.fillMaxSize().clipToBounds())

        RainLegend(table, Modifier.align(Alignment.TopStart).padding(12.dp))

        // Österreich/Schweiz: das Kartenbild ist nur das DWD-Radar und reicht nicht überall hin
        val noRadar = state.selected?.let { p ->
            de.kirakodo.weathernow.data.Region.of(p.lat, p.lon) != null && de.kirakodo.weathernow.data.AlpineSources.dwdCover(p.lat, p.lon) < 0.3f
        } == true
        if (noRadar) {
            Text(
                "Das Kartenbild (DWD) reicht nicht bis hierher. „Jetzt“, Zeitstrahl und Push nutzen das Wetter vor Ort und stimmen trotzdem.",
                color = wn.ink, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, end = 70.dp, top = 68.dp)
                    .clip(RoundedCornerShape(10.dp)).background(wn.bg.copy(alpha = .92f)).padding(horizontal = 10.dp, vertical = 6.dp),
            )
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
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp).fillMaxWidth().shadow(6.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp)).background(wn.bg).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
        ) {
            val frames = area?.frames.orEmpty()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                if (frames.isNotEmpty()) {
                    val clock by remember { derivedStateOf { HHMM.format(Instant.ofEpochSecond(Math.round(atSec() / 60) * 60)) } }
                    val rel by remember { derivedStateOf { relTime(atSec(), nowSec) } }
                    Text(clock, color = wn.ink, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, style = TextStyle(fontFeatureSettings = "tnum"))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(if (area?.cached == true) "Offline · letztes Radar" else rel, color = if (area?.cached == true) wn.muted else wn.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(state.selected?.name ?: "", color = wn.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Text(loadError ?: "Radar wird geladen …", color = wn.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
                if (area == null && loadError == null) CircularProgressIndicator(color = wn.accent, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                if (frames.isNotEmpty() && !live) Box(
                    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).border(1.5.dp, wn.accent, RoundedCornerShape(20.dp))
                        .clickable { playing = false; live = true }.padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Jetzt", color = wn.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
            if (loadError != null && frames.isNotEmpty()) Text(loadError!!, color = wn.muted, fontSize = 12.sp)
            if (forecast != null && frames.isNotEmpty()) Row(
                Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(wn.surface2).padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val wet = forecast.startMin != null
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (wet) wn.accent else wn.dry))
                Spacer(Modifier.width(8.dp))
                Text("Meldung: ", color = wn.muted, fontSize = 13.sp)
                Text(forecast.headline(), color = wn.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (frames.size > 1) Row(modifier = Modifier.padding(top = 8.dp)) {
                FilledIconButton(
                    onClick = { live = false; playing = !playing },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = wn.accent, contentColor = wn.onAccent),
                    modifier = Modifier.size(46.dp),
                ) {
                    if (playing) Text("❚❚", color = wn.onAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { contentDescription = "Anhalten" })
                    else Icon(Icons.Filled.PlayArrow, "Abspielen")
                }
                Spacer(Modifier.width(16.dp))
                RadarTimeline(
                    frames, remember(frames, forecast) { timelineValues(frames, forecast) }, forecast?.threshold ?: .2f, table, startSec, endSec, nowSec, atSec,
                    onScrub = { sec, first ->
                        playing = false; live = false
                        // Tippen gleitet zur Stelle, beim Ziehen folgt die Karte direkt dem Finger
                        scope.launch { minute.animateTo(minuteOf(sec), spring(stiffness = if (first) 600f else 6000f)) }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        }

        // Knöpfe rechts: Karte und Farben, Gewitter, zurück zum Ort
        Column(Modifier.align(Alignment.TopEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MapButton(de.kirakodo.weathernow.R.drawable.ic_layers, "Karte und Farben", menu) { menu = !menu }
            MapButton(de.kirakodo.weathernow.R.drawable.ic_storm, "Gewitter", stormOn) { stormOn = !stormOn; stormCard = true; stormFit = stormOn; stormId = null }
            MapButton(de.kirakodo.weathernow.R.drawable.ic_center, "Zurück zum Ort") {
                state.selected?.let { map.controller.animateTo(GeoPoint(it.lat, it.lon), START_ZOOM, 500L) }
            }
        }
        if (menu) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Schließen") { menu = false })
            LayerMenu(
                style, { style = it; prefs.mapStyle = it }, classic, { classic = it; prefs.mapClassic = it },
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 68.dp),
            )
        }
    }
}
