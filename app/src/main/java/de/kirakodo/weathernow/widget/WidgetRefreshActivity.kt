package de.kirakodo.weathernow.widget

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import de.kirakodo.weathernow.MainActivity
import de.kirakodo.weathernow.data.LocationHelper
import de.kirakodo.weathernow.data.Net
import de.kirakodo.weathernow.data.Prefs
import de.kirakodo.weathernow.data.RadarRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tipp auf ↻ im Widget: holt Standort und Vorhersage neu, ohne die App zu öffnen.
 * Muss eine sichtbare Activity sein: Ohne „Immer zulassen“ (Play-Version) gibt Android den Standort
 * nur heraus, solange etwas von der App zu sehen ist. Darum die kleine Meldung unten am Bildschirm.
 */
class WidgetRefreshActivity : ComponentActivity() {
    private lateinit var label: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!LocationHelper.hasPermission(this)) {
            // Die App fragt beim Start nach der Berechtigung
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        val dp = resources.displayMetrics.density
        label = TextView(this).apply {
            text = "Standort wird aktualisiert …"
            textSize = 14f
            setTextColor(0xFFF2F5FA.toInt())
            setPadding((20 * dp).toInt(), (12 * dp).toInt(), (20 * dp).toInt(), (12 * dp).toInt())
            background = GradientDrawable().apply { setColor(0xF20B1220.toInt()); cornerRadius = 24 * dp }
        }
        setContentView(label, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        window.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        window.attributes = window.attributes.apply { y = (96 * dp).toInt() }
        // Startbildschirm bleibt währenddessen bedienbar
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)

        lifecycleScope.launch {
            val error = withTimeoutOrNull(25_000) { refresh() } ?: "Dauert zu lange, bitte später nochmal"
            if (error.isNotEmpty()) { label.text = error; delay(2500) }
            finish()
        }
    }

    /** Leer = alles geladen, sonst kurzer Hinweis. */
    private suspend fun refresh(): String {
        val c = applicationContext
        if (!Net.online(c)) return "Kein Internet"
        val prefs = Prefs(c)
        val located = runCatching { LocationHelper.refreshGps(c, prefs) }.getOrNull() != null
        val shown = WidgetConfig.placeIds(c)
        val selected = prefs.selectedPlace()
        val loaded = coroutineScope {
            (prefs.places.filter { it.isGps || it.id in shown } + selected).distinctBy { it.id }.map { p ->
                async { runCatching { RadarRepository.forecast(p, prefs) }.getOrNull()?.also { prefs.saveForecast(it) } }
            }.awaitAll()
        }
        Widgets.updateAll(c)
        return when {
            !located -> "Standort nicht verfügbar"
            loaded.any { it == null } -> "Wetterdienst nicht erreichbar"
            else -> ""
        }
    }

    /** Andere App geöffnet oder Bildschirm aus: abbrechen, der Standort wäre ohnehin gesperrt. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }
}
