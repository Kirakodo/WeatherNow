package de.kirakodo.weathernow.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Farben aus Vorschlag 1 "Klar" (hell) und Vorschlag 2 "Nacht" (dunkel). */
@Immutable
data class WnColors(
    val dark: Boolean,
    val bg: Color, val surface: Color, val surface2: Color,
    val ink: Color, val muted: Color,
    val accent: Color, val onAccent: Color,
    val track: Color, val r1: Color, val r2: Color, val r3: Color,
    val snow: Color, val dry: Color,
    val navBg: Color, val navActive: Color, val navActiveInk: Color,
    val radius: Dp, val ringWidth: Dp,
) {
    val levels get() = listOf(track, r1, r2, r3)
}

val LightWn = WnColors(
    false, Color(0xFFF5F7FA), Color.White, Color(0xFFEEF2F7),
    Color(0xFF0E1726), Color(0xFF5B6678),
    Color(0xFF2F6BFF), Color.White,
    Color(0xFFE1E7F0), Color(0xFFA9C8FF), Color(0xFF4A86FF), Color(0xFF1A3AB8),
    Color(0xFF7A5CFF), Color(0xFF3DBE8B),
    Color.White, Color(0xFF2F6BFF), Color.White,
    16.dp, 26.dp,
)

val DarkWn = WnColors(
    true, Color(0xFF0B1220), Color(0xFF141E33), Color(0xFF1B2740),
    Color(0xFFF2F5FA), Color(0xFFA3AFC2),
    Color(0xFF4FD1FF), Color(0xFF0B1220),
    Color(0xFF24304A), Color(0xFF1F6FB2), Color(0xFF2FA8FF), Color(0xFFBDEBFF),
    Color(0xFFB8A6FF), Color(0xFF4FE0A8),
    Color(0xFF141E33), Color(0xFF4FD1FF), Color(0xFF0B1220),
    24.dp, 18.dp,
)

val LocalWn = staticCompositionLocalOf { LightWn }

@Composable
fun WnTheme(dark: Boolean, content: @Composable () -> Unit) {
    val wn = if (dark) DarkWn else LightWn
    val scheme = if (dark) {
        darkColorScheme(primary = wn.accent, onPrimary = wn.onAccent, background = wn.bg, surface = wn.surface, onSurface = wn.ink, onBackground = wn.ink)
    } else {
        lightColorScheme(primary = wn.accent, onPrimary = wn.onAccent, background = wn.bg, surface = wn.surface, onSurface = wn.ink, onBackground = wn.ink)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalWn provides wn) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
