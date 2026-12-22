package za.lc79.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import za.lc79.dash.data.TripMeter

class TripActions(val onReset: (Int) -> kotlin.Unit = {})

private fun hm(ms: Long): String { val m = ms / 60_000; return "${m / 60}:${"%02d".format(m % 60)}" }
private fun f(v: Double?, d: Int = 1) = v?.let { String.format(Locale.US, "%.${d}f", it) } ?: "--"

@Composable
private fun TripCard(index: Int, m: TripMeter, onReset: () -> kotlin.Unit, modifier: Modifier) {
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(confirm) { if (confirm) { delay(4_000); confirm = false } }
    Card(modifier) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("TRIP ${index + 1}", size = 16f, color = C.Text)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    Button(if (confirm) "TAP AGAIN TO RESET" else "RESET") {
                        if (confirm) { onReset(); confirm = false } else confirm = true
                    }
                }
            }
            Label("since " + SimpleDateFormat("EEE d MMM HH:mm", Locale.US).format(Date(m.startWallMs)), size = 12f)
            Row(verticalAlignment = Alignment.Bottom) {
                Num(U.cfg.dist(m.km, 1), 64f)
                Unit(" ${U.cfg.distUnit}", 20f, Modifier.padding(bottom = scaledDp(12f)))
            }
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) { Row2("TIME", "${hm(m.engineMs)} h"); Row2("MOVING", "${hm(m.movingMs)} h"); Row2("MAX SPEED", "${U.cfg.dist(m.maxKmh)} ${U.cfg.speedUnit}") }
                Column(Modifier.weight(1f)) { Row2("AVG SPEED", "${U.cfg.dist(m.avgKmh)} ${U.cfg.speedUnit}"); Row2("FUEL USED", "${f(m.litres)} L"); Row2("AVERAGE", "${U.cfg.econ(m.l100)} ${U.cfg.econUnit}") }
            }
        }
    }
}

@Composable
private fun Row2(label: String, value: String) {
    Column(Modifier.padding(bottom = scaledDp(6f))) {
        Label(label, size = 11f)
        Num(value, 24f)
    }
}

/** Trip 1 and Trip 2 in detail, each with its own reset (two taps, so it cannot be hit by accident). */
@Composable
fun TripScreen(meters: List<TripMeter>, a: TripActions, onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("TRIPS", size = 18f, color = C.Text)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { Button("CLOSE", onClose) }
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                    for (i in 0..1) {
                        val m = meters.getOrNull(i) ?: TripMeter(startWallMs = System.currentTimeMillis())
                        TripCard(i, m, { a.onReset(i) }, Modifier.weight(1f).fillMaxSize())
                    }
                }
                Label("Counts while the engine runs, even with the screen off, and is saved on this device. Each trip resets on its own.", size = 12f)
            }
        }
    }
}
