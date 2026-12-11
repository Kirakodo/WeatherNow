package de.kirakodo.weathernow.widget

import androidx.glance.appwidget.GlanceAppWidget

/** Bisheriges Widget ("Zeitstrahl"), Name bleibt, damit schon platzierte Widgets weiterlaufen. */
class RainWidgetReceiver : WnReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TimelineWidget()
}
