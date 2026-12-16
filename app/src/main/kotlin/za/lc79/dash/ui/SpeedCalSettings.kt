package za.lc79.dash.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import za.lc79.dash.settings.SpeedCalMode
import za.lc79.dash.settings.SpeedCalUi

class SpeedCalActions(
    val onMode: (SpeedCalMode) -> kotlin.Unit = {},
    val onNudge: (Double) -> kotlin.Unit = {},
    val onFreeze: () -> kotlin.Unit = {},
    val onReset: () -> kotlin.Unit = {},
)

private fun pct(f: Double) = "%+.1f%%".format(java.util.Locale.US, (f - 1.0) * 100.0)

/** Tyre-size speed correction: learned from GPS (AUTO), typed in (MANUAL) or off. */
@Composable
fun SpeedCalCard(u: SpeedCalUi, a: SpeedCalActions) {
    var confirmReset by remember { mutableStateOf(false) }
    LaunchedEffect(confirmReset) { if (confirmReset) { kotlinx.coroutines.delay(4_000); confirmReset = false } }
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Label("SPEED CALIBRATION (TYRE SIZE)", size = 13f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("MODE", Modifier.width(scaledDp(150f)), size = 14f)
                Choice("AUTO (GPS)", u.mode == SpeedCalMode.AUTO) { a.onMode(SpeedCalMode.AUTO) }
                Spacer(Modifier.width(scaledDp(8f)))
                Choice("MANUAL", u.mode == SpeedCalMode.MANUAL) { a.onMode(SpeedCalMode.MANUAL) }
                Spacer(Modifier.width(scaledDp(8f)))
                Choice("OFF", u.mode == SpeedCalMode.OFF) { a.onMode(SpeedCalMode.OFF) }
            }
            val applied = if (u.mode == SpeedCalMode.OFF || u.factor == 1.0) "none (speed as the ECU reports it)" else "${pct(u.factor)} on the ECU speed"
            Label("Applied: $applied", size = 13f, color = if (u.factor == 1.0) C.Dim else C.Ok)
            when (u.mode) {
                SpeedCalMode.AUTO -> {
                    Label(
                        if (u.autoFactor != null) "Learned: ${pct(u.autoFactor)} from ${u.samples} clean samples."
                        else "Learning: ${u.samples} of ${u.needed} clean samples. Needs steady driving above 40 km/h with a GPS fix.",
                        size = 12f, color = if (u.autoFactor != null) C.Ok else C.Warn,
                    )
                    Label("GPS: ${u.lastGps}", size = 12f)
                    if (u.lastReason.isNotEmpty()) Label("Last: ${u.lastReason}" + if (u.rejects.isNotEmpty()) "   (skipped: ${u.rejects})" else "", size = 12f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (u.autoFactor != null) { Button("KEEP AS MANUAL") { a.onFreeze() }; Spacer(Modifier.width(scaledDp(8f))) }
                        Button(if (confirmReset) "TAP AGAIN" else "RESET LEARNING") { if (confirmReset) { a.onReset(); confirmReset = false } else confirmReset = true }
                    }
                }
                SpeedCalMode.MANUAL -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("CORRECTION", Modifier.width(scaledDp(150f)), size = 14f)
                    Button("−") { a.onNudge(-0.5) }
                    Label(" %+.1f%% ".format(java.util.Locale.US, u.manualPct), Modifier.width(scaledDp(90f)), size = 16f, color = C.Text)
                    Button("+") { a.onNudge(0.5) }
                }
                SpeedCalMode.OFF -> {}
            }
            Label(
                "Bigger tyres make the ECU, and so this dashboard, under-read speed and distance. This scales speed, trip distance, L/100 and range; " +
                    "gear detection is unaffected. Trip meters already counted are not changed.",
                size = 11f,
            )
        }
    }
}
