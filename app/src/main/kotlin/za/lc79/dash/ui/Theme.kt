package za.lc79.dash.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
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
    private fun c(night: Long, dayC: Long) = Color(if (day) dayC else night)
    val Bg: Color get() = c(0xFF0B0C0F, 0xFFD6D9DE)
    val Card: Color get() = c(0xFF1B1E23, 0xFFFAFAFB)
    val Border: Color get() = c(0xFF3A404A, 0xFFC0C6CE)
    val Track: Color get() = c(0xFF343942, 0xFFD3D7DD)
    val Key: Color get() = c(0xFF2D3139, 0xFFD2D8E0)        // buttons
    val Well: Color get() = c(0xFF0F1114, 0xFFEBEEF2)       // text fields, lists set into a card
    val Text: Color get() = c(0xFFF6F7F9, 0xFF0C0E12)
    val Dim: Color get() = c(0xFFA7ADB8, 0xFF4A515D)
    val Red: Color get() = c(0xFFFF2D2D, 0xFFD0070D)        // brand accent: dials, bars
    val RedText: Color get() = c(0xFFFF6B66, 0xFFB5060B)    // red that is read, not just seen
    val OnRed: Color get() = Color.White                    // anything on [RedFill]
    val Warn: Color get() = c(0xFFFFB020, 0xFF9A4D00)       // amber: getting hot / getting low
    val Danger: Color get() = c(0xFFFF1F1F, 0xFFD50000)     // pulsing card FILL, never plain text
    val Ok: Color get() = c(0xFF5FE3A1, 0xFF08713A)         // charging, connected
    val RedFill: Brush get() = if (day) Brush.verticalGradient(listOf(Color(0xFFE01A1C), Color(0xFFB5060B))) else Brush.verticalGradient(listOf(Color(0xFFFF3B35), Color(0xFFC40D12)))
    val CardFill: Brush get() = if (day) Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF3F4F6))) else Brush.verticalGradient(listOf(Color(0xFF22252B), Color(0xFF15171B)))
    val CardEdge: Brush get() = if (day) Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFCDD2D9))) else Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x00FFFFFF)))
}

/** Global text size step (see AppSettings.textStep): multiplies every font size. */
object UiScale { var text by mutableStateOf(1.12f) }

/** Display units from the settings (see [za.lc79.dash.settings.Units]). */
object U { var cfg by mutableStateOf(za.lc79.dash.settings.Units()) }

/** Saira (SIL Open Font License, licenses/Saira-OFL.txt). */
val Cond = FontFamily(
    Font(R.font.saira_light, FontWeight.Light),
    Font(R.font.saira_regular, FontWeight.Normal),
    Font(R.font.saira_medium, FontWeight.Medium),
    Font(R.font.saira_semibold, FontWeight.SemiBold),
)

/** Default for every text: Saira's own line spacing is very loose (1.6), so it is set here. */
val BaseText = TextStyle(
    fontFamily = Cond, fontWeight = FontWeight.Medium, lineHeight = 1.22.em,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** UI scale relative to a 960x540dp layout, so it fits any head-unit screen. */
val LocalScale = compositionLocalOf { 1f }
