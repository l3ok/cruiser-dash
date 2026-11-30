package za.lc79.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.util.Locale
import za.lc79.dash.data.EngineState
import za.lc79.dash.settings.GearCaptureState

class GearActions(
    val onCapture: (Int) -> kotlin.Unit = {},
    val onCancel: () -> kotlin.Unit = {},
    val onCount: (Int) -> kotlin.Unit = {},
    val onReset: () -> kotlin.Unit = {},
)

/** Teach the app this vehicle's gear ratios by driving: pick a gear, hold a steady speed, tap CAPTURE. */
@Composable
fun GearScreen(e: EngineState?, ratios: List<Double>, cap: GearCaptureState, a: GearActions, onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            val ratio = if (e?.rpm != null && (e.speedKmh ?: 0) >= 8) e.rpm / e.speedKmh!!.toDouble() else null
            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("GEAR CALIBRATION", size = 18f, color = C.Text)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { Button("CLOSE", onClose) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                    LiveStat("RPM", e?.rpm?.toString() ?: "--", Modifier.weight(1f))
                    LiveStat("SPEED km/h", e?.speedKmh?.toString() ?: "--", Modifier.weight(1f))
                    LiveStat("RPM PER KM/H", ratio?.let { String.format(Locale.US, "%.1f", it) } ?: "--", Modifier.weight(1.2f))
                    LiveStat("DETECTED GEAR", e?.gear?.toString() ?: "--", Modifier.weight(1f))
                }
                Label(
                    "Drive in ONE gear at a steady speed (8 km/h or more, clutch fully out, no gear change). Tap CAPTURE for that gear and keep steady for 8 seconds.",
                    size = 13f,
                )
                Card(Modifier.weight(1f).fillMaxWidth()) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(scaledDp(20f))) {
                        val half = (ratios.size + 1) / 2
                        for (col in 0..1) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                                val range = if (col == 0) 0 until half else half until ratios.size
                                for (i in range) {
                                    val g = i + 1
                                    val capturing = cap.active && cap.gear == g
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Label("GEAR $g", Modifier.width(scaledDp(80f)), size = 15f, color = C.Text)
                                        Num(String.format(Locale.US, "%.1f", ratios[i]), 26f, modifier = Modifier.width(scaledDp(90f)))
                                        Unit("rpm/kmh", 12f, Modifier.width(scaledDp(70f)))
                                        Spacer(Modifier.weight(1f))
                                        if (capturing) Button("${(cap.progress * 100).toInt()}%  CANCEL") { a.onCancel() }
                                        else Button("CAPTURE") { a.onCapture(g) }
                                    }
                                }
                            }
                        }
                    }
                }
                Label(cap.message.ifEmpty { "Detected gear on the dashboard uses these ratios. Different gearbox or tyres? Capture each gear once." }, size = 13f, color = C.Warn)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("GEARS", Modifier.width(scaledDp(70f)), size = 14f)
                    Button("−") { a.onCount(ratios.size - 1) }
                    Num(" ${ratios.size} ", 24f)
                    Button("+") { a.onCount(ratios.size + 1) }
                    Spacer(Modifier.width(scaledDp(24f)))
                    Button("RESET TO DEFAULT") { a.onReset() }
                }
            }
        }
    }
}

@Composable
private fun LiveStat(label: String, value: String, modifier: Modifier) {
    Card(modifier) {
        Column {
            Label(label, size = 12f)
            Num(value, 36f)
        }
    }
}
