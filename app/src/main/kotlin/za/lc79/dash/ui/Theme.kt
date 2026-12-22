package za.lc79.dash.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import za.lc79.dash.R

/**
 * Colours for the current mode. [day] is Compose state, so every composable and canvas that reads a colour redraws
 * the moment the mode flips. Night = black and red; day = light, high-contrast for sunlight.
 */
object C {
    var day by mutableStateOf(false)
    val Bg: Color get() = if (day) Color(0xFFF2F2F2) else Color(0xFF000000)
    val Card: Color get() = if (day) Color(0xFFFFFFFF) else Color(0xFF121212)
    val Border: Color get() = if (day) Color(0xFFBDBDBD) else Color(0xFF262626)
    val Track: Color get() = if (day) Color(0xFFD6D6D6) else Color(0xFF2A2A2A)
    val Text: Color get() = if (day) Color(0xFF080808) else Color(0xFFFFFFFF)
    val Dim: Color get() = if (day) Color(0xFF434343) else Color(0xFF9A9A9A)
    val Red: Color get() = if (day) Color(0xFFC40000) else Color(0xFFE10600)      // brand accent: arcs, logo, fills
    val Warn: Color get() = if (day) Color(0xFFB35A00) else Color(0xFFFFB020)     // amber: getting hot / getting low
    val Danger: Color get() = if (day) Color(0xFFD50000) else Color(0xFFFF1F1F)   // pulsing card FILL, never plain text
    val Ok: Color get() = if (day) Color(0xFF0B7A33) else Color(0xFF3DDC84)       // charging only
}

/** Global text size step (see AppSettings.textStep): multiplies every font size. */
object UiScale { var text by mutableStateOf(1.12f) }

/** Display units from the settings (see [za.lc79.dash.settings.Units]). */
object U { var cfg by mutableStateOf(za.lc79.dash.settings.Units()) }

val Cond = FontFamily(
    Font(R.font.barlow_condensed_medium, FontWeight.Medium),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

/** UI scale relative to a 960x540dp layout, so it fits any head-unit screen. */
val LocalScale = compositionLocalOf { 1f }
