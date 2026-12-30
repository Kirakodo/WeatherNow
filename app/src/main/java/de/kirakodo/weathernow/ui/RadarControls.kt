package de.kirakodo.weathernow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kirakodo.weathernow.data.MapFrame
import de.kirakodo.weathernow.data.RadarColors
import java.time.Instant
import kotlin.math.ln
import kotlin.math.roundToInt

/** Deckende Farbe für eine Regenstärke (Balken und Legende). */
private fun solid(table: IntArray, mmh: Float) = Color(table[RadarColors.level(mmh)] or (0xFF shl 24))

/** Runder Knopf auf der Karte. */
@Composable
internal fun MapButton(icon: Int, label: String, active: Boolean = false, onClick: () -> Unit) {
    val wn = LocalWn.current
    Box(
        Modifier.size(46.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(if (active) wn.accent else wn.bg)
            .clickable(role = Role.Button, onClickLabel = label) { onClick() }
            .semantics { if (active) stateDescription = "an" },
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), label, tint = if (active) wn.onAccent else wn.ink, modifier = Modifier.size(22.dp)) }
}

/** Kleine Farbskala oben links, darunter die Quellen. */
@Composable
internal fun RainLegend(table: IntArray, modifier: Modifier = Modifier) {
    val wn = LocalWn.current
    Column(modifier.width(168.dp).clip(RoundedCornerShape(14.dp)).background(wn.bg.copy(alpha = .92f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
        val colors = remember(table) { listOf(.25f, .5f, 1f, 2f, 4f, 8f, 16f, 40f).map { solid(table, it) } }
        Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(Brush.horizontalGradient(colors)))
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (t in listOf("Leicht", "Mittel", "Stark")) Text(t, color = wn.muted, fontSize = 11.sp)
        }
    }
}

/** Auswahl für Kartenstil und Regenfarben. */
@Composable
internal fun LayerMenu(style: Int, onStyle: (Int) -> Unit, classic: Boolean, onClassic: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val wn = LocalWn.current
    Column(
        modifier.width(264.dp).shadow(8.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(wn.bg).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Karte", color = wn.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Choice(listOf("Dunkel", "Satellit", "Hell"), style, onStyle)
        Text("Regenfarben", color = wn.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Choice(listOf("Blau", "Klassisch"), if (classic) 1 else 0) { onClassic(it == 1) }
        Text("Radar, Gewitter, Warnungen © DWD\nKarte © Esri, HERE, Garmin, OSM", color = wn.muted, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun Choice(names: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val wn = LocalWn.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(wn.surface2).padding(3.dp)) {
        names.forEachIndexed { i, n ->
            val a = i == selected
            Box(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp)).background(if (a) wn.accent else Color.Transparent)
                    .selectable(selected = a, role = Role.RadioButton) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) { Text(n, color = if (a) wn.onAccent else wn.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/**
 * Zeitleiste: Balken = Regen am Ort ([values] je Bild in mm/h, ab [thr] nass), gestrichelt = jetzt. Tippen oder ziehen wählt die Zeit stufenlos.
 * [atSec] wird nur beim Zeichnen gelesen, damit beim Ziehen nicht die ganze Seite neu aufgebaut wird.
 */
@Composable
internal fun RadarTimeline(
    frames: List<MapFrame>, values: List<Float>, thr: Float, table: IntArray, startSec: Long, endSec: Long, nowSec: Long, atSec: () -> Double,
    onScrub: (sec: Double, first: Boolean) -> Unit, modifier: Modifier = Modifier,
) {
    val wn = LocalWn.current
    val tm = rememberTextMeasurer()
    val scrub by rememberUpdatedState(onScrub)
    val ticks = remember(startSec, endSec) {
        val step = 1800L
        generateSequence((startSec + step - 1) / step * step) { it + step }.takeWhile { it <= endSec }
            .map { it to HHMM.format(Instant.ofEpochSecond(it)) }.toList()
    }
    val span = (endSec - startSec).coerceAtLeast(1)
    Canvas(
        modifier.height(66.dp)
            .semantics {
                contentDescription = "Zeit auf der Karte"
                val at = atSec()
                stateDescription = HHMM.format(Instant.ofEpochSecond(at.toLong())) + " Uhr"
                progressBarRangeInfo = ProgressBarRangeInfo(((at - startSec) / span).toFloat().coerceIn(0f, 1f), 0f..1f)
                setProgress { scrub(startSec + it.toDouble() * span, true); true }
            }
            .pointerInput(startSec, endSec) {
                fun sec(x: Float) = startSec + (x / size.width).coerceIn(0f, 1f).toDouble() * span
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    scrub(sec(down.position.x), true)
                    horizontalDrag(down.id) { scrub(sec(it.position.x), false); it.consume() }
                }
            },
    ) {
        val base = 42.dp.toPx()
        val at = atSec()
        fun x(sec: Double) = ((sec - startSec) / span * size.width).toFloat()
        val slot = size.width / (frames.size - 1).coerceAtLeast(1)
        val bw = (slot - 2.dp.toPx()).coerceAtLeast(2.dp.toPx())
        frames.forEachIndexed { k, f ->
            val mm = values.getOrElse(k) { 0f }
            val wet = mm >= thr
            val bh = if (wet) (10 + ln((mm / .2f).coerceAtLeast(1f)) * 7f).coerceAtMost(36f).dp.toPx() else 4.dp.toPx()
            val s = f.time.epochSecond.toDouble()
            // Der erste und letzte Balken ragt sonst über den Rand
            val left = (x(s) - bw / 2).coerceIn(0f, size.width - bw)
            drawRoundRect(
                if (wet) solid(table, mm.coerceAtLeast(.2f)) else wn.track, Offset(left, base - bh), Size(bw, bh), CornerRadius(2.dp.toPx()),
                alpha = if (!wet || s <= at) 1f else .6f,
            )
        }
        val nx = x(nowSec.toDouble())
        if (nowSec in startSec..endSec) {
            drawLine(wn.accent, Offset(nx, 2.dp.toPx()), Offset(nx, base), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
        }
        for ((s, t) in ticks) {
            val l = tm.measure(t, TextStyle(color = wn.muted, fontSize = 11.sp))
            drawText(l, topLeft = Offset((x(s.toDouble()) - l.size.width / 2f).coerceIn(0f, (size.width - l.size.width).coerceAtLeast(0f)), size.height - l.size.height))
        }
        val px = x(at).coerceIn(0f, size.width)
        drawRoundRect(wn.ink, Offset(px - 2.dp.toPx(), 0f), Size(4.dp.toPx(), base), CornerRadius(2.dp.toPx()))
        drawCircle(wn.bg, 11.dp.toPx(), Offset(px, base))
        drawCircle(wn.ink, 9.dp.toPx(), Offset(px, base))
    }
}

/** „jetzt“, „in 25 Min“, „vor 10 Min“ */
internal fun relTime(atSec: Double, nowSec: Long): String {
    val m = ((atSec - nowSec) / 60).roundToInt()
    return if (m == 0) "jetzt" else if (m > 0) "in $m Min" else "vor ${-m} Min"
}

/** Regen am Ort je Radarbild: im Zeitraum der Meldung deren Zahlen (wie Startseite und Push), davor das Radar. */
internal fun timelineValues(frames: List<MapFrame>, f: de.kirakodo.weathernow.data.Forecast?): List<Float> = frames.map { fr ->
    val m = f?.let { ((fr.time.toEpochMilli() - it.createdAtMillis) / 60_000.0).roundToInt() }
    if (f != null && m != null && m >= -2 && m < f.minutes.size) (maxOf(m - 2, 0)..minOf(m + 2, f.minutes.size - 1)).maxOf { f.minutes[it] }
    else fr.here ?: 0f
}
