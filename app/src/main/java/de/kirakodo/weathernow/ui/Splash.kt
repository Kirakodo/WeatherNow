package de.kirakodo.weathernow.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text

private val SplashBg = Color(0xFF08111C)
private val DropFill = Color(0xFF0F2A44)
private val RingCol = Color(0xFF2D5F8A)
private val Cyan = Color(0xFF00E5FF)

private const val TOTAL = 3300f   // ms: Logo fertig ~2.2 s, Name ~2.4 s, Ausblenden ab 2.85 s

/** Tropfen-Umriss des Logos im 512er-Raster (wie logo-03.svg). */
private fun dropPath() = Path().apply {
    moveTo(256f, 70f)
    cubicTo(256f, 70f, 120f, 230f, 120f, 320f)
    arcTo(androidx.compose.ui.geometry.Rect(Offset(256f, 320f), 136f), 180f, -180f, false)
    cubicTo(392f, 230f, 256f, 70f, 256f, 70f)
    close()
}

private fun seg(t: Float, start: Float, dur: Float, ease: Boolean = true): Float {
    val p = ((t - start) / dur).coerceIn(0f, 1f)
    return if (ease) FastOutSlowInEasing.transform(p) else p
}

/** Start-Animation „Radar-Scan“: Tropfen zeichnet sich, Ringe erscheinen, Zeiger dreht eine Runde. Tippen überspringt. */
@Composable
fun SplashAnimation(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val t = remember { Animatable(0f) }
    val noMotion = remember {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    LaunchedEffect(Unit) {
        if (noMotion) { onDone(); return@LaunchedEffect }
        t.animateTo(TOTAL, tween(TOTAL.toInt(), easing = LinearEasing))
        onDone()
    }
    val drop = remember { dropPath() }
    val measure = remember { PathMeasure().apply { setPath(drop, false) } }
    val partial = remember { Path() }
    val now = t.value

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = 1f - seg(t.value, 2850f, 450f) }
            .background(SplashBg)
            .clickable(remember { MutableInteractionSource() }, indication = null) { onDone() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(width = 150.dp, height = 202.dp)) {
                val time = t.value
                val k = size.width / 312f
                scale(k, k, pivot = Offset.Zero) {
                    translate(-100f, -50f) {
                        // Füllung
                        val fill = seg(time, 600f, 400f)
                        if (fill > 0f) drawPath(drop, DropFill.copy(alpha = fill))
                        clipPath(drop) {
                            // Radarringe nacheinander
                            listOf(40f, 85f, 130f).forEachIndexed { i, r ->
                                val p = seg(time, 800f + i * 150f, 350f)
                                if (p > 0f) drawCircle(RingCol.copy(alpha = p), r * (0.4f + 0.6f * p), Offset(256f, 320f), style = Stroke(7f))
                            }
                            // Zeiger mit Schweif: eine volle Runde, endet in Logo-Stellung
                            if (time >= 1100f) {
                                val deg = -360f + 360f * seg(time, 1100f, 1100f)
                                rotate(deg, Offset(256f, 320f)) {
                                    drawArc(
                                        Brush.linearGradient(listOf(Cyan.copy(alpha = 0f), Cyan.copy(alpha = .7f)), Offset(256f, 0f), Offset(400f, 0f)),
                                        startAngle = -90f, sweepAngle = 58f, useCenter = true,
                                        topLeft = Offset(86f, 150f), size = Size(340f, 340f)
                                    )
                                    drawLine(Cyan, Offset(256f, 320f), Offset(370f, 230f), 12f, StrokeCap.Round)
                                }
                            }
                        }
                        drawCircle(Color.White.copy(alpha = seg(time, 800f, 300f)), 14f, Offset(256f, 320f))
                        // Umriss zeichnet sich
                        val len = measure.length * seg(time, 0f, 900f)
                        partial.reset()
                        measure.getSegment(0f, len, partial, true)
                        drawPath(partial, Cyan, style = Stroke(8f, cap = StrokeCap.Round))
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            val name = seg(now, 1900f, 500f)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Color(0xFFE8F1FB))) { append("Weather") }
                    withStyle(SpanStyle(color = Cyan)) { append("Now") }
                },
                fontSize = 28.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer { alpha = name; translationY = (1f - name) * 12.dp.toPx() }
            )
        }
    }
}
