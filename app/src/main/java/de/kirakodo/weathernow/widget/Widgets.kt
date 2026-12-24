package de.kirakodo.weathernow.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.currentState
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.LocalSize
import androidx.glance.ImageProvider
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import de.kirakodo.weathernow.MainActivity
import de.kirakodo.weathernow.R
import de.kirakodo.weathernow.data.Forecast
import de.kirakodo.weathernow.data.Place
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.data.intensityLabel
import de.kirakodo.weathernow.data.intensityLevel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Die Widget-Arten. */
enum class WidgetKind { SMALL, RING, BAR, INFO, TIMELINE, PLACES }

private val HM = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

/** Farben eines Widgets aus seinen Einstellungen. */
private class Look(c: Context, cfg: WidgetConfig) {
    val dark = when (cfg.theme) {
        1 -> false
        2 -> true
        else -> (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    private val alpha = (cfg.opacity.coerceIn(0, 100) * 255 / 100)
    val bgInt = ((alpha shl 24) or (if (dark) 0x0B1220 else 0xF4F7FB))
    val bg = ColorProvider(Color(bgInt))
    val inkInt = if (dark) 0xFFF2F5FA.toInt() else 0xFF0E1622.toInt()
    val ink = ColorProvider(Color(inkInt))
    val muted = ColorProvider(Color(if (dark) 0xFFA3AFC2 else 0xFF5B6678))
    val track = Color(if (dark) 0xFF24304A else 0xFFDCE3EE)
    val accentInt = WidgetConfig.ACCENTS[cfg.accent.coerceIn(0, WidgetConfig.ACCENTS.lastIndex)].toInt()
    val accent = ColorProvider(Color(accentInt))
    val scale = if (cfg.textSize == 1) 1.2f else 1f
    private val fontScale = c.resources.configuration.fontScale.coerceIn(0.8f, 2f)
    fun sp(v: Int): TextUnit = (v * scale).sp
    /** Ungefähre Höhe einer Textzeile in dp (inkl. System-Schriftgröße). */
    fun line(v: Int): Int = (v * scale * fontScale * 1.32f).toInt() + 1
}

/** Platz im Widget (ohne Innenabstand), um je nach Größe Teile weg- oder kleinerzulassen. */
private class Space(val w: Int, val h: Int)

@Composable
private fun space(): Space {
    val s = LocalSize.current
    return Space((s.width.value - 24).toInt().coerceAtLeast(0), (s.height.value - 24).toInt().coerceAtLeast(0))
}

/** Gemeinsame Basis: liest Einstellungen + Vorhersage und zeichnet je nach Art. */
abstract class WnWidget(private val kind: WidgetKind) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(0)
        provideContent {
            // Zähler lesen: ändert er sich (Widgets.updateAll), wird neu gezeichnet und alles frisch geladen.
            currentState<Preferences>()[REV]
            val cfg = WidgetConfig.load(context, appWidgetId)
            val prefs = Prefs(context)
            val place = prefs.places.firstOrNull { it.id == cfg.placeId } ?: prefs.selectedPlace()
            // Offline: letzte Vorhersage auf „jetzt“ vorrücken, statt veraltete Minuten zu zeigen
            val f = prefs.loadForecast(place.id)?.aged()
            val all = prefs.places.map { it to prefs.loadForecast(it.id)?.aged() }
            val look = Look(context, cfg)
            Box(
                GlanceModifier.fillMaxSize().background(look.bg).cornerRadius(22.dp).padding(12.dp)
                    .clickable(actionStartActivity<MainActivity>()),
            ) {
                when (kind) {
                    WidgetKind.SMALL -> Small(look, cfg, place, f)
                    WidgetKind.RING -> RingW(look, cfg, place, f)
                    WidgetKind.BAR -> BarW(look, cfg, place, f)
                    WidgetKind.INFO -> InfoW(look, cfg, place, f)
                    WidgetKind.TIMELINE -> TimelineW(look, cfg, place, f)
                    WidgetKind.PLACES -> PlacesW(look, cfg, all)
                }
            }
        }
    }
}

private val REV = longPreferencesKey("rev")

private fun placeName(p: Place) = if (p.isGps) p.subtitle.ifBlank { "Mein Standort" } else p.name

private fun ring(f: Forecast?, look: Look, sizePx: Int = 220): Bitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    val sw = sizePx * 0.09f
    val r = RectF(sw, sw, sizePx - sw, sizePx - sw)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = sw; strokeCap = Paint.Cap.ROUND }
    p.color = look.track.let { android.graphics.Color.argb((it.alpha * 255).toInt(), (it.red * 255).toInt(), (it.green * 255).toInt(), (it.blue * 255).toInt()) }
    cv.drawArc(r, 0f, 360f, false, p)
    if (f != null) {
        val s = f.startMin
        val prog = when {
            s == null -> 1f
            f.raining -> (f.endMin ?: 120) / 120f
            else -> 1f - s / 120f
        }
        p.color = look.accentInt
        cv.drawArc(r, -90f, 360f * prog.coerceIn(0.03f, 1f), false, p)
    }
    val (num, unit) = f?.bigNumber() ?: ("–" to "")
    val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = look.inkInt; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        textSize = sizePx * if (num.length <= 2) 0.34f else 0.26f
    }
    cv.drawText(num, sizePx / 2f, sizePx / 2f + t.textSize * 0.25f, t)
    t.typeface = Typeface.DEFAULT; t.textSize = sizePx * 0.11f
    cv.drawText(unit, sizePx / 2f, sizePx / 2f + sizePx * 0.24f, t)
    return bmp
}

@Composable
private fun Bars(look: Look, f: Forecast, height: Int) {
    Row(GlanceModifier.fillMaxWidth().height(height.dp), verticalAlignment = Alignment.Bottom) {
        val cols = listOf(look.track, Color(0xFF1F6FB2), Color(0xFF2FA8FF), Color(0xFFE0405A))
        for (i in 0 until 24) {
            val lvl = intensityLevel(f.minutes.getOrElse(i * 5) { 0f }, f.threshold)
            Box(
                GlanceModifier.defaultWeight().height((4 + lvl * (height - 4) / 3).dp).padding(horizontal = 1.dp),
            ) { Box(GlanceModifier.fillMaxSize().background(ColorProvider(cols[lvl])).cornerRadius(2.dp)) {} }
        }
    }
}

@Composable
private fun Header(look: Look, cfg: WidgetConfig, place: Place, f: Forecast?) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (cfg.showPlace) Text((if (place.isGps) "◉ " else "") + placeName(place), maxLines = 1, style = TextStyle(color = look.accent, fontSize = look.sp(12), fontWeight = FontWeight.Bold), modifier = GlanceModifier.defaultWeight())
        else Spacer(GlanceModifier.defaultWeight())
        val parts = listOfNotNull(
            if (cfg.showTemp) f?.temperature?.let { String.format(java.util.Locale.GERMANY, "%.0f°", it) } else null,
            if (cfg.showTime) f?.let { HM.format(Instant.ofEpochMilli(it.dataAtMillis)) } else null,
        )
        RefreshButton(look, parts.joinToString(" · "))
    }
}

/** Temperatur/Uhrzeit und ↻ zusammen als eine Tippfläche: Standort und Vorhersage neu holen. */
@Composable
private fun RefreshButton(look: Look, text: String) {
    Row(GlanceModifier.clickable(actionStartActivity<WidgetRefreshActivity>()), verticalAlignment = Alignment.CenterVertically) {
        Spacer(GlanceModifier.width(10.dp))
        if (text.isNotEmpty()) {
            Text(text, maxLines = 1, style = TextStyle(color = look.muted, fontSize = look.sp(12)))
            Spacer(GlanceModifier.width(6.dp))
        }
        Image(ImageProvider(R.drawable.ic_refresh), "Aktualisieren", GlanceModifier.size((14 * look.scale).toInt().dp), colorFilter = ColorFilter.tint(look.accent))
    }
}

private fun sub(f: Forecast): String {
    val s = f.startMin ?: return "Die nächsten 2 Std. trocken"
    val c = Instant.ofEpochMilli(f.createdAtMillis)
    val a = HM.format(c.plusSeconds(s * 60L))
    val time = f.endMin?.let { "$a – ${HM.format(c.plusSeconds(it * 60L))} Uhr" } ?: if (f.raining) "mind. bis ${HM.format(c.plusSeconds(120 * 60L))} Uhr" else "ab $a Uhr"
    return "$time · ${intensityLabel(f.peakMmh)}"
}

@Composable
private fun Empty(look: Look) = Text("App öffnen zum Laden", style = TextStyle(color = look.ink, fontSize = look.sp(13), fontWeight = FontWeight.Bold))

/** 1) Klein: nur Ring mit Minuten. */
@Composable
private fun Small(look: Look, cfg: WidgetConfig, place: Place, f: Forecast?) {
    val sp = space()
    val showName = cfg.showPlace && sp.h >= 60 + look.line(10)
    val ringDp = minOf(sp.w, sp.h - if (showName) look.line(10) else 0).coerceAtLeast(16)
    Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        Image(ImageProvider(ring(f, look)), "Regen-Ring", GlanceModifier.size(ringDp.dp))
        if (showName) Text(placeName(place), maxLines = 1, style = TextStyle(color = look.accent, fontSize = look.sp(10)))
    }
}

/** 2) Ring: Ring + Satz. */
@Composable
private fun RingW(look: Look, cfg: WidgetConfig, place: Place, f: Forecast?) {
    val sp = space()
    val showHeader = sp.h >= look.line(12) + 56
    val rest = sp.h - if (showHeader) look.line(12) else 0
    val showText = sp.w >= 150
    val ringDp = minOf(rest, if (showText) 96 else sp.w).coerceAtLeast(16)
    val textLines = (rest / look.line(15)).coerceIn(1, 5)
    Column(GlanceModifier.fillMaxSize()) {
        if (showHeader) Header(look, cfg, place, f)
        Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(ring(f, look)), "Regen-Ring", GlanceModifier.size(ringDp.dp))
            if (showText) {
                Spacer(GlanceModifier.width(10.dp))
                Column(GlanceModifier.defaultWeight()) {
                    if (f == null) Empty(look) else {
                        val head = minOf(3, textLines)
                        Text(f.headline(), style = TextStyle(color = look.ink, fontSize = look.sp(15), fontWeight = FontWeight.Bold), maxLines = head)
                        if (textLines > head) Text(sub(f), style = TextStyle(color = look.accent, fontSize = look.sp(12)), maxLines = minOf(2, textLines - head))
                    }
                }
            }
        }
    }
}

/** 3) Leiste: Satz + 2-Stunden-Balken (breit, flach). */
@Composable
private fun BarW(look: Look, cfg: WidgetConfig, place: Place, f: Forecast?) {
    val sp = space()
    val head = look.line(15)
    // Reihenfolge der Wichtigkeit: Satz, Balken, Kopfzeile.
    val showHeader = sp.h >= look.line(12) + head + 14
    val barH = (sp.h - head - (if (showHeader) look.line(12) else 0) - 2).coerceAtMost(40)
    Column(GlanceModifier.fillMaxSize(), verticalAlignment = if (showHeader) Alignment.Top else Alignment.CenterVertically) {
        if (showHeader) Header(look, cfg, place, f)
        if (f == null) { Empty(look); return@Column }
        Text(f.headline(), style = TextStyle(color = look.ink, fontSize = look.sp(15), fontWeight = FontWeight.Bold), maxLines = 1)
        if (barH >= 8) {
            Spacer(GlanceModifier.defaultWeight())
            Bars(look, f, barH)
        } else if (sp.h >= head + look.line(12)) {
            Text(sub(f), style = TextStyle(color = look.accent, fontSize = look.sp(12)), maxLines = 1)
        }
    }
}

/** 4) Info: Beginn / Stärkste / Ende als Kacheln. */
@Composable
private fun InfoW(look: Look, cfg: WidgetConfig, place: Place, f: Forecast?) {
    val sp = space()
    val hdr = look.line(12)
    val head = look.line(15)
    val tileFull = look.line(11) + look.line(16) + 12   // Bezeichnung über Wert
    val tileFlat = look.line(13) + 10                   // Bezeichnung und Wert nebeneinander
    val tileOneLineW = sp.w >= 240                      // „Max 18:40“ passt dreimal nebeneinander
    val withHeader = sp.h >= hdr + head + 6 + tileFlat
    val avail = sp.h - head - 6 - if (withHeader) hdr else 0
    val mode = when {
        avail >= tileFull -> 2
        avail >= tileFlat && tileOneLineW -> 1
        else -> 0
    }
    val subH = look.line(12)
    val showHdr = if (mode == 0) sp.h >= hdr + head + subH else withHeader || mode == 2
    val showSub = mode == 0 && sp.h - head - (if (showHdr) hdr else 0) >= subH
    Column(GlanceModifier.fillMaxSize(), verticalAlignment = if (showHdr) Alignment.Top else Alignment.CenterVertically) {
        if (showHdr) Header(look, cfg, place, f)
        if (f == null) { Empty(look); return@Column }
        Text(f.headline(), style = TextStyle(color = look.ink, fontSize = look.sp(15), fontWeight = FontWeight.Bold), maxLines = 1)
        val s = f.startMin
        val begin = s?.let { if (f.raining) "jetzt" else f.at(it) } ?: "–"
        val peak = f.peakMin?.let { f.at(it) } ?: "–"
        val end = f.endMin?.let { f.at(it) } ?: if (s == null) "–" else "offen"
        if (mode == 0) {
            // Zu flach für Kacheln: Zeiten als eine Zeile, statt leerer Balken.
            if (showSub) Text(sub(f), style = TextStyle(color = look.accent, fontSize = look.sp(12)), maxLines = 1)
            return@Column
        }
        Spacer(GlanceModifier.height(6.dp))
        Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
            Tile(look, "Beginn", begin, mode == 2)
            Spacer(GlanceModifier.width(6.dp))
            Tile(look, if (mode == 2) "Stärkste" else "Max", peak, mode == 2)
            Spacer(GlanceModifier.width(6.dp))
            Tile(look, "Ende", end, mode == 2)
        }
    }
}

@Composable
private fun androidx.glance.layout.RowScope.Tile(look: Look, label: String, value: String, tall: Boolean) {
    if (tall) {
        Column(
            GlanceModifier.defaultWeight().fillMaxHeight().background(ColorProvider(look.track)).cornerRadius(12.dp).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, maxLines = 1, style = TextStyle(color = look.muted, fontSize = look.sp(11)))
            Text(value, maxLines = 1, style = TextStyle(color = look.accent, fontSize = look.sp(16), fontWeight = FontWeight.Bold))
        }
    } else {
        Row(
            GlanceModifier.defaultWeight().fillMaxHeight().background(ColorProvider(look.track)).cornerRadius(10.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("$label ", maxLines = 1, style = TextStyle(color = look.muted, fontSize = look.sp(11)))
            Text(value, maxLines = 1, style = TextStyle(color = look.accent, fontSize = look.sp(13), fontWeight = FontWeight.Bold))
        }
    }
}

private fun Forecast.at(m: Int) = HM.format(Instant.ofEpochMilli(createdAtMillis).plusSeconds(m * 60L))

/** 5) Zeitstrahl: Satz, Unterzeile, große Balken mit Uhrzeiten. */
@Composable
private fun TimelineW(look: Look, cfg: WidgetConfig, place: Place, f: Forecast?) {
    val sp = space()
    val hdr = look.line(12); val head = look.line(17); val subH = look.line(12); val lbl = look.line(10)
    // Wichtigkeit: Satz, Balken, Unterzeile, Kopfzeile, Uhrzeiten. Balken mind. 12 dp.
    var rest = sp.h - head - 12
    val showSub = rest >= subH; if (showSub) rest -= subH
    val showHeader = rest >= hdr; if (showHeader) rest -= hdr
    val showLabels = rest >= lbl + 8; if (showLabels) rest -= lbl
    val barH = (rest + 12).coerceIn(0, 56)
    Column(GlanceModifier.fillMaxSize()) {
        if (showHeader) Header(look, cfg, place, f)
        if (f == null) { Empty(look); return@Column }
        Text(f.headline(), style = TextStyle(color = look.ink, fontSize = look.sp(17), fontWeight = FontWeight.Bold), maxLines = 1)
        if (showSub) Text(sub(f), style = TextStyle(color = look.accent, fontSize = look.sp(12)), maxLines = 1)
        if (barH < 8) return@Column
        Spacer(GlanceModifier.defaultWeight())
        Bars(look, f, barH)
        if (showLabels) Row(GlanceModifier.fillMaxWidth()) {
            Text("jetzt", style = TextStyle(color = look.muted, fontSize = look.sp(10)), modifier = GlanceModifier.defaultWeight())
            Text(f.at(60), style = TextStyle(color = look.muted, fontSize = look.sp(10)), modifier = GlanceModifier.defaultWeight())
            Text(f.at(120), style = TextStyle(color = look.muted, fontSize = look.sp(10)))
        }
    }
}

/** 6) Orte: alle Favoriten mit Status. */
@Composable
private fun PlacesW(look: Look, cfg: WidgetConfig, all: List<Pair<Place, Forecast?>>) {
    val sp = space()
    val rowH = look.line(13) + 6
    val showTitle = sp.h >= look.line(12) + 4 + rowH * minOf(2, all.size.coerceAtLeast(1))
    val fit = ((sp.h - if (showTitle) look.line(12) + 4 else 0) / rowH).coerceIn(1, 5)
    Column(GlanceModifier.fillMaxSize(), verticalAlignment = if (showTitle) Alignment.Top else Alignment.CenterVertically) {
        if (showTitle) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Meine Orte", maxLines = 1, style = TextStyle(color = look.accent, fontSize = look.sp(12)), modifier = GlanceModifier.defaultWeight())
                RefreshButton(look, "")
            }
            Spacer(GlanceModifier.height(4.dp))
        }
        all.take(fit).forEach { (p, f) ->
            Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                val dot = when {
                    f == null -> look.track
                    f.startMin == null -> Color(0xFF4CD38A)
                    f.raining -> Color(0xFFE0405A)
                    else -> Color(look.accentInt)
                }
                Box(GlanceModifier.size(8.dp).background(ColorProvider(dot)).cornerRadius(4.dp)) {}
                Spacer(GlanceModifier.width(8.dp))
                Text((if (p.isGps) "◉ " else "") + placeName(p), maxLines = 1, style = TextStyle(color = look.ink, fontSize = look.sp(13), fontWeight = FontWeight.Bold), modifier = GlanceModifier.defaultWeight())
                Text(f?.let { short(it) } ?: "–", maxLines = 1, style = TextStyle(color = look.muted, fontSize = look.sp(12)))
                if (cfg.showTemp) f?.temperature?.let { Text(String.format(java.util.Locale.GERMANY, "  %.0f°", it), style = TextStyle(color = look.muted, fontSize = look.sp(12))) }
            }
        }
    }
}

private fun short(f: Forecast): String {
    val s = f.startMin ?: return "trocken"
    return when {
        f.raining -> f.endMin?.let { "${f.kind} bis ${f.at(it)}" } ?: "${f.kind}"
        else -> "${f.kind} ab ${f.at(s)}"
    }
}

// ---------- die einzelnen Widgets ----------
class SmallWidget : WnWidget(WidgetKind.SMALL)
class RingWidget : WnWidget(WidgetKind.RING)
class BarWidget : WnWidget(WidgetKind.BAR)
class InfoWidget : WnWidget(WidgetKind.INFO)
class TimelineWidget : WnWidget(WidgetKind.TIMELINE)
class PlacesWidget : WnWidget(WidgetKind.PLACES)

abstract class WnReceiver : GlanceAppWidgetReceiver() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        appWidgetIds.forEach { WidgetConfig.remove(context, it) }
    }
}
class SmallWidgetReceiver : WnReceiver() { override val glanceAppWidget: GlanceAppWidget = SmallWidget() }
class RingWidgetReceiver : WnReceiver() { override val glanceAppWidget: GlanceAppWidget = RingWidget() }
class BarWidgetReceiver : WnReceiver() { override val glanceAppWidget: GlanceAppWidget = BarWidget() }
class InfoWidgetReceiver : WnReceiver() { override val glanceAppWidget: GlanceAppWidget = InfoWidget() }
class PlacesWidgetReceiver : WnReceiver() { override val glanceAppWidget: GlanceAppWidget = PlacesWidget() }

/** Alle Widgets neu zeichnen. */
object Widgets {
    private fun all() = listOf(SmallWidget(), RingWidget(), BarWidget(), InfoWidget(), TimelineWidget(), PlacesWidget())

    suspend fun updateAll(c: Context) {
        val mgr = GlanceAppWidgetManager(c)
        val now = System.currentTimeMillis()
        all().forEach { w ->
            runCatching {
                mgr.getGlanceIds(w.javaClass).forEach { gid ->
                    updateAppWidgetState(c, PreferencesGlanceStateDefinition, gid) { it.toMutablePreferences().apply { this[REV] = now } }
                }
            }
            runCatching { w.updateAll(c) }
        }
    }
}
