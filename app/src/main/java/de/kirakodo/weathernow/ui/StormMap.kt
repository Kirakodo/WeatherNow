package de.kirakodo.weathernow.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.net.Uri
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kirakodo.weathernow.R
import de.kirakodo.weathernow.data.Geo
import de.kirakodo.weathernow.data.StormApproach
import de.kirakodo.weathernow.data.StormCell
import de.kirakodo.weathernow.data.StormTarget
import de.kirakodo.weathernow.data.StormWarning
import de.kirakodo.weathernow.data.Storms
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import java.time.Instant
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Farben der DWD-Warnstufen: gelb, orange, rot, violett. */
internal fun stormColor(level: Int): Int = when (level) {
    4 -> 0xFFB04CFF.toInt()
    3 -> 0xFFF0384F.toInt()
    2 -> 0xFFFF8A1F.toInt()
    else -> 0xFFFFD02E.toInt()
}

/** Warnflächen und Blitze, liegt unter den Ortsnamen. */
internal class StormAreaOverlay : Overlay() {
    var warnings: List<StormWarning> = emptyList()
        set(v) { field = v; geo = v.map { w -> w.rings.map { r -> r.map { GeoPoint(it.first, it.second) } } } }
    var lightning: Bitmap? = null
    private var geo: List<List<List<GeoPoint>>> = emptyList()
    private val corners = Storms.lightningCorners.map { GeoPoint(it.first, it.second) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val img = Paint(Paint.FILTER_BITMAP_FLAG)
    private val p = Point()
    private val matrix = Matrix()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        line.strokeWidth = 1.5f * map.resources.displayMetrics.density
        warnings.forEachIndexed { i, w ->
            val path = Path().apply { fillType = Path.FillType.EVEN_ODD }
            for (ring in geo[i]) {
                ring.forEachIndexed { k, g -> map.projection.toPixels(g, p); if (k == 0) path.moveTo(p.x.toFloat(), p.y.toFloat()) else path.lineTo(p.x.toFloat(), p.y.toFloat()) }
                path.close()
            }
            fill.color = stormColor(w.level); fill.alpha = 50; c.drawPath(path, fill)
            line.color = stormColor(w.level); line.alpha = 200; c.drawPath(path, line)
        }
        lightning?.let { b ->
            val dst = FloatArray(8)
            corners.forEachIndexed { i, g -> map.projection.toPixels(g, p); dst[i * 2] = p.x.toFloat(); dst[i * 2 + 1] = p.y.toFloat() }
            val w = b.width.toFloat(); val h = b.height.toFloat()
            matrix.setPolyToPoly(floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, dst, 0, 4)
            img.alpha = 190
            c.drawBitmap(b, matrix, img)
        }
    }
}

/** Gewitter mit bisheriger Zugbahn und Richtung der nächsten Stunde (Punkte alle 15 Min). Antippen wählt aus. */
internal class StormCellOverlay(private val onTap: (StormCell) -> Unit) : Overlay() {
    var cells: List<StormCell> = emptyList()
    var selectedId: String? = null
    /** Zeitpunkt des gezeigten Radarbildes, damit Gewitter und Regen zusammenpassen. */
    var showAt: Long? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    private fun px(map: MapView, g: Pair<Double, Double>) = Point().also { map.projection.toPixels(GeoPoint(g.first, g.second), it) }
    private fun base() = showAt ?: System.currentTimeMillis()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val d = map.resources.displayMetrics.density
        val t = base()
        for (s in cells.sortedBy { it.level + if (it.id == selectedId) 10 else 0 }) {
            val col = stormColor(s.level)
            val here = px(map, s.at(t))
            // bisher
            paint.style = Paint.Style.STROKE; paint.color = col; paint.alpha = 130; paint.strokeWidth = 3 * d
            paint.pathEffect = DashPathEffect(floatArrayOf(2 * d, 6 * d), 0f)
            if (s.track.size > 1) {
                val path = Path()
                s.track.forEachIndexed { i, g -> val q = px(map, g); if (i == 0) path.moveTo(q.x.toFloat(), q.y.toFloat()) else path.lineTo(q.x.toFloat(), q.y.toFloat()) }
                c.drawPath(path, paint)
            }
            paint.pathEffect = null
            // nächste Stunde
            if (s.speedKmh >= 5) {
                val end = px(map, s.at(t + 3_600_000L))
                paint.color = android.graphics.Color.WHITE; paint.alpha = 200; paint.strokeWidth = 5 * d
                c.drawLine(here.x.toFloat(), here.y.toFloat(), end.x.toFloat(), end.y.toFloat(), paint)
                paint.color = col; paint.alpha = 255; paint.strokeWidth = 3 * d
                c.drawLine(here.x.toFloat(), here.y.toFloat(), end.x.toFloat(), end.y.toFloat(), paint)
                paint.style = Paint.Style.FILL
                for (m in 15..60 step 15) { val q = px(map, s.at(t + m * 60_000L)); c.drawCircle(q.x.toFloat(), q.y.toFloat(), 4 * d, paint) }
                val dx = (end.x - here.x).toFloat(); val dy = (end.y - here.y).toFloat(); val l = hypot(dx, dy)
                if (l > 24 * d) {
                    val ux = dx / l; val uy = dy / l; val a = 11 * d
                    c.drawPath(Path().apply {
                        moveTo(end.x + ux * a, end.y + uy * a)
                        lineTo(end.x - uy * a * .7f, end.y + ux * a * .7f)
                        lineTo(end.x + uy * a * .7f, end.y - ux * a * .7f)
                        close()
                    }, paint)
                }
            }
            // Symbol
            val r = (if (s.id == selectedId) 17 else 13) * d
            val x = here.x.toFloat(); val y = here.y.toFloat()
            paint.style = Paint.Style.FILL
            paint.color = android.graphics.Color.WHITE; c.drawCircle(x, y, r + 2 * d, paint)
            paint.color = col; c.drawCircle(x, y, r, paint)
            paint.color = if (s.level == 1) 0xFF20242C.toInt() else android.graphics.Color.WHITE
            val k = r / 13f
            c.drawPath(Path().apply {
                moveTo(x + 1.5f * k, y - 9 * k); lineTo(x - 6 * k, y + 1.5f * k); lineTo(x - 1 * k, y + 1.5f * k)
                lineTo(x - 2.5f * k, y + 9 * k); lineTo(x + 6 * k, y - 2.5f * k); lineTo(x + 0.8f * k, y - 2.5f * k); close()
            }, paint)
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, map: MapView): Boolean {
        val d = map.resources.displayMetrics.density
        val hit = cells.map { s -> val q = px(map, s.at(base())); s to hypot(q.x - e.x, q.y - e.y) }.minByOrNull { it.second } ?: return false
        if (hit.second > 28 * d) return false
        onTap(hit.first)
        return true
    }
}

/** Google Maps (oder Browser) mit der Route zum Treffpunkt öffnen. */
private fun openRoute(ctx: Context, t: StormTarget) {
    val url = String.format(java.util.Locale.ROOT, "https://www.google.com/maps/dir/?api=1&destination=%.5f,%.5f&travelmode=driving", t.lat, t.lon)
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** Infos zum gewählten (sonst nächsten) Gewitter über dem Radar-Regler. */
@Composable
internal fun StormCard(
    a: StormApproach?, target: StormTarget?, count: Int, stand: Long?, error: String?, incomplete: Boolean,
    placeName: String, onShow: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier,
) {
    val wn = LocalWn.current
    val ctx = LocalContext.current
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(wn.bg.copy(alpha = .95f)).padding(horizontal = 14.dp, vertical = 10.dp)) {
        val standText = stand?.let { "Stand ${HHMM.format(Instant.ofEpochMilli(it))} Uhr" }
        if (a == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when { error != null -> error; stand == null -> "Gewitter werden geladen …"; else -> "Gerade keine Gewitter" },
                        color = wn.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    )
                    if (error == null && standText != null) Text("in Deutschland und Umgebung · $standText", color = wn.muted, fontSize = 12.sp)
                    if (incomplete) Text("Blitze oder Warnungen gerade nicht verfügbar", color = wn.muted, fontSize = 12.sp)
                }
                HideButton(onHide)
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().clickable { onShow() }, verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_storm), null, tint = Color(stormColor(a.cell.level)), modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${a.cell.label} · ${a.km.roundToInt()} km ${Geo.where(a.dir)}", color = wn.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(stormLine(a), color = wn.ink, fontSize = 13.sp, lineHeight = 17.sp)
                Text(
                    listOfNotNull("von $placeName", if (count > 1) "$count Gewitter" else null, standText).joinToString(" · "),
                    color = wn.muted, fontSize = 12.sp, lineHeight = 16.sp,
                )
                if (error != null) Text(error, color = wn.muted, fontSize = 12.sp)
                if (incomplete) Text("Blitze oder Warnungen gerade nicht verfügbar", color = wn.muted, fontSize = 12.sp)
            }
            HideButton(onHide)
        }
        Spacer(Modifier.height(8.dp))
        if (target != null) {
            Button(
                onClick = { openRoute(ctx, target) }, colors = ButtonDefaults.buttonColors(containerColor = wn.accent, contentColor = wn.onAccent),
                modifier = Modifier.fillMaxWidth().height(44.dp),
            ) { Text("Hinfahren · ca. ${target.driveMin} Min", fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
            Text(
                "Ziel ${Storms.SAFE_KM.roundToInt()} km neben der Zugbahn. Abstand halten!",
                color = wn.muted, fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 4.dp),
            )
        } else {
            Text("Zu weit weg, um es in 90 Min einzuholen", color = wn.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun HideButton(onHide: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onHide, modifier = Modifier.size(44.dp)) {
        Icon(androidx.compose.material.icons.Icons.Filled.Close, "Info ausblenden", tint = LocalWn.current.muted, modifier = Modifier.size(20.dp))
    }
}

/** „zieht nach Osten, 55 km/h · in 25 Min hier“ */
internal fun stormLine(a: StormApproach): String {
    val move = if (a.cell.speedKmh < 5) "zieht kaum" else "zieht nach ${Geo.towards(a.cell.heading)}, ${a.cell.speedKmh.roundToInt()} km/h"
    val near = when {
        a.inMin < 3 -> if (a.cell.speedKmh < 5) "" else " · entfernt sich"
        a.closestKm < 3 && a.inMin < 90 -> " · in ${a.inMin} Min hier"
        a.inMin >= 90 -> " · kommt näher"
        else -> " · in ${a.inMin} Min ${a.closestKm.roundToInt()} km nah"
    }
    return move + near
}

/** Zoom und Kartenmitte (lat, lon), sodass alle Punkte zwischen [top] und [bottom] Pixeln Rand sichtbar sind. */
internal fun fitMap(points: List<Pair<Double, Double>>, w: Float, h: Float, top: Float, bottom: Float, tile: Double = 256.0): Triple<Double, Double, Double>? {
    if (w <= 0 || h <= 0) return null
    val free = (h - top - bottom).coerceAtLeast(h * .15f)
    val us = points.map { (it.second + 180) / 360 }
    val vs = points.map { p -> val s = kotlin.math.sin(p.first * Math.PI / 180); 0.5 - kotlin.math.ln((1 + s) / (1 - s)) / (4 * Math.PI) }
    val du = (us.max() - us.min()).coerceAtLeast(1e-6); val dv = (vs.max() - vs.min()).coerceAtLeast(1e-6)
    val zoom = kotlin.math.log2(minOf(w * .75 / (tile * du), free * .7 / (tile * dv))).coerceIn(5.0, 10.0)
    val world = tile * Math.pow(2.0, zoom)
    val v = (vs.max() + vs.min()) / 2 + (h / 2 - (top + free / 2)) / world
    val lat = Math.toDegrees(2 * kotlin.math.atan(kotlin.math.exp(Math.PI * (1 - 2 * v))) - Math.PI / 2)
    return Triple(zoom, lat, (us.max() + us.min()) / 2 * 360 - 180)
}
