package za.lc79.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import za.lc79.dash.data.EngineState
import za.lc79.dash.data.FuelInfo
import za.lc79.dash.data.TripStatus

class FuelActions(
    val onTrip: (Boolean) -> kotlin.Unit = {},
    val onFull: () -> kotlin.Unit = {},
    val onSetLevel: (Double) -> kotlin.Unit = {},
    val onExportTrip: () -> String? = { null },
    val onStartCal: () -> kotlin.Unit = {},
    val onCancelCal: () -> kotlin.Unit = {},
    val onFinishCal: (Double) -> String = { "" },
    val onNudge: (Double) -> kotlin.Unit = {},
    val onResetModel: () -> kotlin.Unit = {},
    val onResetAverage: () -> String = { "" },
)

private fun fmt(v: Number?, d: Int = 1) = v?.let { String.format(Locale.US, "%.${d}f", it.toDouble()) } ?: "--"

/**
 * Fuel lab: live estimate, trip/average figures, and a guided on-device calibration (no log upload needed).
 * Open it by tapping the Fuel card on the dashboard.
 */
@Composable
fun FuelScreen(e: EngineState?, fuel: FuelInfo?, trip: TripStatus, a: FuelActions, onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            var fillText by remember { mutableStateOf("") }
            var levelText by remember { mutableStateOf("") }
            var msg by remember { mutableStateOf("") }
            var confirmAvg by remember { mutableStateOf(false) }
            androidx.compose.runtime.LaunchedEffect(confirmAvg) { if (confirmAvg) { kotlinx.coroutines.delay(4_000); confirmAvg = false } }
            val cal = fuel?.calibrating == true
            val km = fuel?.kmSince ?: 0.0

            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("FUEL", size = 18f, color = C.Text)
                    Spacer(Modifier.width(scaledDp(12f)))
                    Label("flow = k × rpm × load%   k = ${fmt(fuel?.k, 4)}", size = 12f)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        Button(if (trip.on) "STOP REC" else "START REC") { a.onTrip(!trip.on) }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button("EXPORT TRIP") { msg = a.onExportTrip()?.let { "Saved Downloads/$it" } ?: "No trip file to export" }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button("CLOSE", onClose)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    Stat("NOW", U.cfg.econ(e?.instL100), U.cfg.econUnit, Modifier.weight(1f))
                    Stat("FLOW", fmt(e?.fuelRateLph), "L/h", Modifier.weight(1f))
                    Stat("AVG SINCE FILL", U.cfg.econ(fuel?.avgL100), U.cfg.econUnit, Modifier.weight(1.2f))
                    Stat("TANK LEFT", fmt(fuel?.litresLeft, 0), "L", Modifier.weight(1f))
                    Stat("RANGE", U.cfg.dist(e?.rangeKm), U.cfg.distUnit, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    val tt = fuel?.thisTrip; val lt = fuel?.lastTrip
                    Stat("THIS TRIP", U.cfg.dist(tt?.km, 1), "${U.cfg.distUnit}  ·  ${U.cfg.econ(tt?.l100)} ${U.cfg.econUnit}", Modifier.weight(1.5f))
                    Stat("LAST TRIP", U.cfg.dist(lt?.km, 1), "${U.cfg.distUnit}  ·  ${U.cfg.econ(lt?.l100)} ${U.cfg.econUnit}", Modifier.weight(1.5f))
                    Stat("7-DAY AVERAGE", U.cfg.econ(fuel?.avg7dL100), U.cfg.econUnit, Modifier.weight(1.2f))
                    Stat("TRIPS SAVED", (fuel?.tripCount ?: 0).toString(), "", Modifier.weight(0.9f))
                }
                Card(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(7f))) {
                        Label("FUEL CALIBRATION" + if (cal) "  ·  RUNNING" else "", size = 14f, color = if (cal) C.Warn else C.Text)
                        if (!cal) {
                            Label("1  Fill the tank to the brim at the pump (stop at the first click).", size = 13f, color = C.Text)
                            Label("2  Tap START, then drive as normal: 100 km or more gives the best result.", size = 13f, color = C.Text)
                            Label("3  Fill to the brim again, come back here, enter the litres the pump gave and tap FINISH.", size = 13f, color = C.Text)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button("START CALIBRATION  (tank is full now)") { a.onStartCal(); msg = "" }
                            }
                        } else {
                            Label("Driven ${fmt(km, 0)} km  ·  estimated ${fmt(fuel?.usedSince)} L" + (fuel?.avgL100?.let { "  ·  ${fmt(it)} L/100" } ?: ""), size = 14f, color = C.Text)
                            Box(Modifier.fillMaxWidth().height(scaledDp(8f)).clip(RoundedCornerShape(50)).background(C.Track)) {
                                Box(Modifier.fillMaxWidth((km / 100.0).toFloat().coerceIn(0f, 1f)).height(scaledDp(8f)).clip(RoundedCornerShape(50)).background(if (km >= 20) C.Ok else C.Red))
                            }
                            Label(if (km < 20) "Keep driving: at least 20 km is needed (100 km or more is best)." else "Ready. Fill to the brim, enter the litres and tap FINISH.", size = 13f, color = if (km < 20) C.Warn else C.Ok)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                NumberField(fillText, { fillText = it }, "litres the pump gave", Modifier.width(scaledDp(200f)))
                                Spacer(Modifier.width(scaledDp(8f)))
                                Button("FINISH") { fillText.toDoubleOrNull()?.let { msg = a.onFinishCal(it); fillText = "" } }
                                Spacer(Modifier.width(scaledDp(8f)))
                                Button("CANCEL") { a.onCancelCal() }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("TRIM", size = 12f)
                            Spacer(Modifier.width(scaledDp(8f)))
                            Button("−5%") { a.onNudge(0.95) }
                            Spacer(Modifier.width(scaledDp(6f)))
                            Button("+5%") { a.onNudge(1.05) }
                            Spacer(Modifier.width(scaledDp(6f)))
                            Button("RESET MODEL") { a.onResetModel() }
                            Spacer(Modifier.width(scaledDp(6f)))
                            Button(if (confirmAvg) "TAP AGAIN" else "RESET AVERAGE") {
                                if (confirmAvg) { msg = a.onResetAverage(); confirmAvg = false } else confirmAvg = true
                            }
                            Spacer(Modifier.width(scaledDp(14f)))
                            Button("TANK FULL") { a.onFull(); msg = "Tank set to full. The average was not changed." }
                            Spacer(Modifier.width(scaledDp(8f)))
                            NumberField(levelText, { levelText = it }, "litres in tank", Modifier.width(scaledDp(150f)))
                            Spacer(Modifier.width(scaledDp(6f)))
                            Button("SET") { levelText.toDoubleOrNull()?.let { a.onSetLevel(it); msg = "Level set."; levelText = "" } }
                        }
                        Label(msg.ifEmpty { fuel?.message ?: "" }, size = 12f, color = C.Warn)
                        fuel?.history?.take(2)?.forEach { Label("past: $it", size = 11f) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, unit: String, modifier: Modifier) {
    Card(modifier) {
        Column {
            Label(label, size = 11f)
            Row(verticalAlignment = Alignment.Bottom) {
                Num(value, 28f)
                if (unit.isNotEmpty()) Unit(" $unit", 12f, Modifier.padding(bottom = scaledDp(4f)))
            }
        }
    }
}

@Composable
private fun NumberField(value: String, onChange: (String) -> kotlin.Unit, hint: String, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(scaledDp(8f))).border(1.dp, C.Border, RoundedCornerShape(scaledDp(8f))).padding(horizontal = scaledDp(10f), vertical = scaledDp(8f))) {
        if (value.isEmpty()) Text(hint, color = C.Dim, fontSize = scaledSp(12f), fontFamily = FontFamily.Monospace)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(color = C.Text, fontSize = scaledSp(14f), fontFamily = FontFamily.Monospace),
            cursorBrush = SolidColor(C.Red),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
