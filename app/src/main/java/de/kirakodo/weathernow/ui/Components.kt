package de.kirakodo.weathernow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kirakodo.weathernow.data.Forecast
import de.kirakodo.weathernow.data.intensityLevel

enum class Tab(val label: String, val icon: ImageVector) {
    NOW("Jetzt", Icons.Filled.Home),
    TIMELINE("Zeitstrahl", Icons.Filled.List),
    RADAR("Radar", Icons.Filled.LocationOn),
    PLACES("Orte", Icons.Filled.Star),
}

@Composable
fun BottomNav(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val wn = LocalWn.current
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(wn.radius + 12.dp))
            .background(wn.navBg)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Tab.entries.forEach { t ->
            val active = t == current
            val col = if (active) wn.navActiveInk else wn.ink
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
                    .clip(RoundedCornerShape(wn.radius + 6.dp))
                    .background(if (active) wn.navActive else Color.Transparent)
                    .clickable { onSelect(t) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(t.icon, contentDescription = null, tint = col, modifier = Modifier.size(20.dp))
                Text(t.label, color = col, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun WnCard(modifier: Modifier = Modifier, padding: Dp = 14.dp, content: @Composable () -> Unit) {
    val wn = LocalWn.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(wn.radius))
            .background(wn.surface)
            .padding(padding),
    ) { content() }
}

@Composable
fun RowScope.InfoCard(label: String, big: String, small: String) {
    val wn = LocalWn.current
    WnCard(Modifier.weight(1f).fillMaxHeight(), padding = 12.dp) {
        Column {
            Text(label, color = wn.muted, fontSize = 12.sp, maxLines = 1)
            Text(big, color = wn.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
            Text(small, color = wn.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
fun WnSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val wn = LocalWn.current
    Switch(
        checked = checked, onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedTrackColor = wn.accent, checkedThumbColor = wn.onAccent,
            uncheckedTrackColor = wn.track, uncheckedThumbColor = Color.White, uncheckedBorderColor = wn.track,
        ),
    )
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val wn = LocalWn.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(wn.radius)).background(wn.surface2).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (v, label) ->
            val a = v == selected
            Box(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(wn.radius - 4.dp))
                    .background(if (a) wn.accent else Color.Transparent).clickable { onSelect(v) },
                contentAlignment = Alignment.Center,
            ) {
                // Schrift verkleinert sich selbst, bis der Text in den Knopf passt
                var size by androidx.compose.runtime.remember(label) { androidx.compose.runtime.mutableFloatStateOf(14f) }
                Text(
                    label, color = if (a) wn.onAccent else wn.ink, fontWeight = FontWeight.SemiBold, fontSize = size.sp,
                    maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 6.dp),
                    onTextLayout = { r -> if (r.hasVisualOverflow && size > 10f) size -= 1f },
                )
            }
        }
    }
}

/** 2-Stunden-Ring: 12 Uhr = jetzt, einmal herum = 120 Minuten. */
@Composable
fun RainRing(f: Forecast?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val wn = LocalWn.current
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val sw = wn.ringWidth.toPx()
            val inset = sw / 2 + 10.dp.toPx()
            val tl = Offset(inset, inset)
            val sz = Size(size.width - inset * 2, size.height - inset * 2)
            drawArc(wn.track, 0f, 360f, false, tl, sz, style = Stroke(sw))
            if (f != null) {
                val cols = wn.levels.let { if (f.isSnow) listOf(it[0], wn.snow.copy(alpha = .5f), wn.snow.copy(alpha = .8f), wn.snow) else it }
                for (m in 0 until 120) {
                    val lvl = intensityLevel(f.minutes[m], f.threshold)
                    if (lvl == 0) continue
                    drawArc(cols[lvl], -90f + m * 3f, 3.2f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Butt))
                }
            }
            // Markierung "jetzt"
            val cx = size.width / 2
            drawLine(wn.ink, Offset(cx, inset - sw / 2 - 6.dp.toPx()), Offset(cx, inset + sw / 2 + 6.dp.toPx()), 6.dp.toPx(), StrokeCap.Round)
        }
        content()
    }
}

@Composable
fun Bars(f: Forecast, modifier: Modifier = Modifier, count: Int = 24, maxHeight: Dp = 104.dp) {
    val wn = LocalWn.current
    Row(modifier.height(maxHeight), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        for (i in 0 until count) {
            val step = 120 / count
            var v = 0f
            for (k in 0 until step) v = maxOf(v, f.minutes[i * step + k])
            val lvl = intensityLevel(v, f.threshold)
            val h = if (lvl == 0) 4.dp else (16 + lvl * 28).dp
            val col = if (f.isSnow && lvl > 0) wn.snow else wn.levels[lvl]
            Box(Modifier.weight(1f).height(h.coerceAtMost(maxHeight)).clip(RoundedCornerShape(3.dp)).background(col))
        }
    }
}
