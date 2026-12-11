package de.kirakodo.weathernow.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.ui.LocalWn
import de.kirakodo.weathernow.ui.Segmented
import de.kirakodo.weathernow.ui.WnSwitch
import de.kirakodo.weathernow.ui.WnTheme
import kotlinx.coroutines.launch

/** Wird beim Platzieren eines Widgets (und bei „Widget bearbeiten“) geöffnet. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        // Abbrechen = Widget wird nicht angelegt (außer bei „Widget bearbeiten“, da bleibt es)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val prefs = Prefs(this)
        setContent {
            WnTheme(isSystemInDarkTheme()) {
                Config(prefs, WidgetConfig.load(this, id)) { cfg ->
                    WidgetConfig.save(this, id, cfg)
                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    finish()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        val ctx = applicationContext
        kotlinx.coroutines.GlobalScope.launch { Widgets.updateAll(ctx) }
    }
}

@Composable
private fun Config(prefs: Prefs, start: WidgetConfig, onSave: (WidgetConfig) -> Unit) {
    val wn = LocalWn.current
    var cfg by remember { mutableStateOf(start) }
    Column(
        Modifier.fillMaxSize().background(wn.bg).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Widget einstellen", color = wn.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        Label("Ort")
        val options = listOf("" to "Wie in der App gewählt") + prefs.places.map { it.id to if (it.isGps) "Mein Standort (Live)" else it.name }
        options.forEach { (pid, name) ->
            val sel = cfg.placeId == pid
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (sel) wn.accent else wn.surface)
                    .clickable { cfg = cfg.copy(placeId = pid) }.padding(horizontal = 16.dp, vertical = 12.dp),
            ) { Text(name, color = if (sel) wn.onAccent else wn.ink, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
        }

        Label("Design")
        Segmented(listOf(0 to "Automatisch", 1 to "Hell", 2 to "Dunkel"), cfg.theme) { cfg = cfg.copy(theme = it) }

        Label("Hintergrund")
        Segmented(listOf(100 to "100 %", 75 to "75 %", 50 to "50 %", 0 to "Durchsichtig"), cfg.opacity) { cfg = cfg.copy(opacity = it) }

        Label("Farbe")
        WidgetConfig.ACCENTS.indices.chunked(5).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { i ->
                    val sel = cfg.accent == i
                    Column(
                        Modifier.width(56.dp).clip(RoundedCornerShape(12.dp)).clickable { cfg = cfg.copy(accent = i) }.padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(40.dp).clip(CircleShape).background(if (sel) wn.ink else Color.Transparent).padding(4.dp)
                                .clip(CircleShape).background(Color(WidgetConfig.ACCENTS[i])),
                        )
                        Text(WidgetConfig.ACCENT_NAMES[i], color = if (sel) wn.ink else wn.muted, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }

        Label("Schriftgröße")
        Segmented(listOf(0 to "Normal", 1 to "Groß"), cfg.textSize) { cfg = cfg.copy(textSize = it) }

        Label("Anzeigen")
        Toggle("Ortsname", cfg.showPlace) { cfg = cfg.copy(showPlace = it) }
        Toggle("Temperatur", cfg.showTemp) { cfg = cfg.copy(showTemp = it) }
        Toggle("Uhrzeit der Daten", cfg.showTime) { cfg = cfg.copy(showTime = it) }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { onSave(cfg) }, colors = ButtonDefaults.buttonColors(containerColor = wn.accent),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Fertig", color = wn.onAccent, fontWeight = FontWeight.Bold) }
        Text("Später ändern: Widget lange drücken → Einstellungen bzw. Stift-Symbol.", color = wn.muted, fontSize = 12.sp)
    }
}

@Composable
private fun Label(t: String) {
    val wn = LocalWn.current
    Text(t.uppercase(), color = wn.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val wn = LocalWn.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = wn.ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
        WnSwitch(on, onChange)
    }
}
