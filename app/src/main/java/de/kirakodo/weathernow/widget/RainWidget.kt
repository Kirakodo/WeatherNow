package de.kirakodo.weathernow.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import de.kirakodo.weathernow.MainActivity
import de.kirakodo.weathernow.data.Forecast
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.data.intensityLevel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class RainWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = Prefs(context)
        val place = prefs.selectedPlace()
        val f = prefs.loadForecast(place.id)
        provideContent { Content(place.name, f) }
    }

    @Composable
    private fun Content(name: String, f: Forecast?) {
        val bg = ColorProvider(Color(0xFF0B1220))
        val ink = ColorProvider(Color(0xFFF2F5FA))
        val mut = ColorProvider(Color(0xFFA3AFC2))
        val acc = ColorProvider(Color(0xFF4FD1FF))
        val fmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
        Column(
            modifier = GlanceModifier.fillMaxSize().background(bg).cornerRadius(24.dp).padding(14.dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Text(name, style = TextStyle(color = mut, fontSize = 12.sp), modifier = GlanceModifier.defaultWeight())
                if (f != null) Text(fmt.format(Instant.ofEpochMilli(f.createdAtMillis)), style = TextStyle(color = mut, fontSize = 12.sp))
            }
            Spacer(GlanceModifier.height(6.dp))
            if (f == null) {
                Text("App öffnen zum Laden", style = TextStyle(color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold))
            } else {
                Text(f.headline(), style = TextStyle(color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold))
                val s = f.startMin
                val sub = when {
                    s == null -> "trocken"
                    else -> {
                        val c = Instant.ofEpochMilli(f.createdAtMillis)
                        val a = fmt.format(c.plusSeconds(s * 60L))
                        val e = f.endMin?.let { fmt.format(c.plusSeconds(it * 60L)) } ?: "offen"
                        "$a bis $e Uhr"
                    }
                }
                Text(sub, style = TextStyle(color = acc, fontSize = 13.sp))
                Spacer(GlanceModifier.height(10.dp))
                Row(modifier = GlanceModifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.Bottom) {
                    val cols = listOf(Color(0xFF24304A), Color(0xFF1F6FB2), Color(0xFF2FA8FF), Color(0xFFBDEBFF))
                    for (i in 0 until 24) {
                        val v = f.minutes.getOrElse(i * 5) { 0f }
                        val lvl = intensityLevel(v, f.threshold)
                        Box(
                            modifier = GlanceModifier.width(5.dp).height((4 + lvl * 10).dp)
                                .background(ColorProvider(cols[lvl])).cornerRadius(2.dp),
                        ) {}
                        Spacer(GlanceModifier.width(2.dp))
                    }
                }
            }
        }
    }
}

class RainWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RainWidget()
}
