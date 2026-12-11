package de.kirakodo.weathernow.widget

import android.content.Context
import org.json.JSONObject

/** Einstellungen je Widget (pro platziertem Widget einzeln). */
data class WidgetConfig(
    /** "" = wie in der App gewählt, sonst Orts-ID (z. B. Live-Standort) */
    val placeId: String = "",
    /** 0 = automatisch, 1 = hell, 2 = dunkel */
    val theme: Int = 0,
    /** Deckkraft des Hintergrunds in Prozent */
    val opacity: Int = 100,
    /** Index in ACCENTS (0 Cyan … 9 Grau) */
    val accent: Int = 0,
    val showPlace: Boolean = true,
    val showTemp: Boolean = true,
    val showTime: Boolean = true,
    /** 0 = normal, 1 = groß */
    val textSize: Int = 0,
) {
    fun toJson(): String = JSONObject()
        .put("p", placeId).put("t", theme).put("o", opacity).put("a", accent)
        .put("sp", showPlace).put("st", showTemp).put("sz", showTime).put("ts", textSize).toString()

    companion object {
        val ACCENTS = listOf(
            0xFF4FD1FF, 0xFF3D8BFF, 0xFF4CD38A, 0xFFA78BFA, 0xFFFFA94D,
            0xFFFF5A5F, 0xFFFF6FB5, 0xFFFFD43B, 0xFF2DD4BF, 0xFF94A3B8,
        )
        val ACCENT_NAMES = listOf("Cyan", "Blau", "Grün", "Lila", "Orange", "Rot", "Pink", "Gelb", "Mint", "Grau")

        private fun sp(c: Context) = c.applicationContext.getSharedPreferences("wn_widgets", Context.MODE_PRIVATE)

        fun load(c: Context, appWidgetId: Int): WidgetConfig {
            val s = sp(c).getString("w_$appWidgetId", null) ?: return WidgetConfig()
            return runCatching {
                val o = JSONObject(s)
                WidgetConfig(
                    o.optString("p"), o.optInt("t"), o.optInt("o", 100), o.optInt("a"),
                    o.optBoolean("sp", true), o.optBoolean("st", true), o.optBoolean("sz", true), o.optInt("ts"),
                )
            }.getOrDefault(WidgetConfig())
        }

        fun save(c: Context, appWidgetId: Int, cfg: WidgetConfig) = sp(c).edit().putString("w_$appWidgetId", cfg.toJson()).apply()
        fun remove(c: Context, appWidgetId: Int) = sp(c).edit().remove("w_$appWidgetId").apply()

        /** Orte, die ein Widget anzeigt (damit der Hintergrund-Check sie mitrechnet). */
        fun placeIds(c: Context): Set<String> =
            sp(c).all.values.mapNotNull { v -> (v as? String)?.let { runCatching { JSONObject(it).optString("p") }.getOrNull() } }
                .filter { it.isNotBlank() }.toSet()
    }
}
