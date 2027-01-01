package za.lc79.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import za.lc79.dash.settings.AppSettings
import za.lc79.dash.settings.DistUnit
import za.lc79.dash.settings.EconUnit
import za.lc79.dash.settings.PressUnit
import za.lc79.dash.settings.TempUnit
import za.lc79.dash.settings.ThemeMode
import za.lc79.dash.settings.Units

private const val DEBUG_TAPS = 5

class SettingsActions(
    val onEdit: ((AppSettings) -> AppSettings) -> kotlin.Unit = {},
    val onAllowBrightness: () -> kotlin.Unit = {},
)

@Composable
internal fun Choice(text: String, selected: Boolean, onClick: () -> kotlin.Unit) {
    Text(
        text, color = if (selected) C.OnRed else C.Text, fontSize = scaledSp(13.5f), maxLines = 1,
        modifier = Modifier.key(on = selected).clickable { onClick() }.padding(horizontal = scaledDp(18f), vertical = scaledDp(9f)),
    )
}

@Composable
private fun Stepper(label: String, value: Int, onChange: (Int) -> kotlin.Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.width(scaledDp(150f)), size = 14f)
        Button("−") { onChange((value - 5).coerceAtLeast(1)) }
        Text(" $value% ", color = C.Text, fontSize = scaledSp(18f), fontFamily = Cond, modifier = Modifier.width(scaledDp(70f)))
        Button("+") { onChange((value + 5).coerceAtMost(100)) }
    }
}

@Composable
private fun <T> UnitRow(label: String, options: List<Pair<String, T>>, selected: T, onPick: (T) -> kotlin.Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
        Label(label, Modifier.width(scaledDp(190f)), size = 14f)
        for ((text, v) in options) Choice(text, v == selected) { onPick(v) }
    }
}

@Composable
private fun UnitsCard(u: Units, onChange: (Units) -> kotlin.Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Label("Units", size = 13f)
            UnitRow("Speed and distance", listOf("km/h · km" to DistUnit.KM, "mph · miles" to DistUnit.MI), u.dist) { onChange(u.copy(dist = it)) }
            UnitRow("Fuel consumption", listOf("L/100 km" to EconUnit.L100, "km/L" to EconUnit.KML, "mpg (UK)" to EconUnit.MPG), u.econ) { onChange(u.copy(econ = it)) }
            UnitRow("Temperature", listOf("°C" to TempUnit.C, "°F" to TempUnit.F), u.temp) { onChange(u.copy(temp = it)) }
            UnitRow("Pressure", listOf("kPa · MPa" to PressUnit.KPA, "bar" to PressUnit.BAR, "psi" to PressUnit.PSI), u.press) { onChange(u.copy(press = it)) }
            Label("Changes what is shown. Calibration screens and recordings stay in km and litres.", size = 12f)
        }
    }
}

@Composable
private fun NumStepper(label: String, text: String, onStep: (Int) -> kotlin.Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.width(scaledDp(130f)), size = 13f)
        Button("−") { onStep(-1) }
        Text(text, color = C.Text, fontSize = scaledSp(18f), fontFamily = Cond, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1, modifier = Modifier.width(scaledDp(96f)))
        Button("+") { onStep(1) }
    }
}

@Composable
private fun AutoVolumeCard(v: za.lc79.dash.audio.AutoVolumeConfig, onChange: (za.lc79.dash.audio.AutoVolumeConfig) -> kotlin.Unit) {
    fun speed(kmh: Int) = "${U.cfg.dist(kmh)} ${U.cfg.speedUnit}"
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Volume by speed", Modifier.width(scaledDp(190f)), size = 13f)
                Toggle("Auto volume", v.on) { onChange(v.copy(on = it)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(40f))) {
                NumStepper("Start speed", speed(v.startKmh)) { onChange(v.copy(startKmh = v.startKmh + 5 * it)) }
                NumStepper("Reference low", "${v.minVol}") { onChange(v.copy(minVol = v.minVol + it)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(40f))) {
                NumStepper("Max speed", speed(v.maxKmh)) { onChange(v.copy(maxKmh = v.maxKmh + 5 * it)) }
                NumStepper("Reference high", "${v.maxVol}") { onChange(v.copy(maxVol = v.maxVol + it)) }
            }
            val ratio = v.maxVol.toFloat() / v.minVol
            val example = Math.round(v.minVol * ratio)
            Label(
                "Not volumes to jump to: a ratio, ${v.minVol} -> ${v.maxVol} (x${"%.1f".format(ratio)}). Below ${speed(v.startKmh)} your volume is left alone. From there it scales up " +
                    "by that ratio, e.g. volume ${v.minVol} becomes $example by ${speed(v.maxKmh)}, then stays. Slowing back down returns you to your own volume. " +
                    "A change you make while it is scaled is kept on top until you slow down again.",
                size = 12f,
            )
        }
    }
}

/** Display, brightness, text size, recording, plus shortcuts to the calibration screens. Tap the logo to open. */
@Composable
fun SettingsScreen(
    s: AppSettings, night: Boolean, canWriteSettings: Boolean, a: SettingsActions,
    onFuelCal: () -> kotlin.Unit, onGearCal: () -> kotlin.Unit, onWifi: () -> kotlin.Unit, onPhones: () -> kotlin.Unit = {}, onFaults: () -> kotlin.Unit = {},
    crash: za.lc79.dash.util.CrashSummary = za.lc79.dash.util.CrashSummary(), diag: DiagActions = DiagActions(),
    update: za.lc79.dash.update.UpdateUi = za.lc79.dash.update.UpdateUi(), updateActions: UpdateActions = UpdateActions(),
    victron: za.lc79.dash.settings.VictronConfig = za.lc79.dash.settings.VictronConfig(), victronLink: za.lc79.dash.data.LinkState = za.lc79.dash.data.LinkState.OFF,
    onSaveVictron: (String, String) -> String? = { _, _ -> null },
    places: za.lc79.dash.nav.PlacesUi = za.lc79.dash.nav.PlacesUi(), auth: za.lc79.dash.nav.AuthUi = za.lc79.dash.nav.AuthUi(), drive: DriveActions = DriveActions(),
    speedCal: za.lc79.dash.settings.SpeedCalUi = za.lc79.dash.settings.SpeedCalUi(), speedCalActions: SpeedCalActions = SpeedCalActions(),
    debug: DebugActions = DebugActions(),
    onClose: () -> kotlin.Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().screenBg()) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            val scroll = androidx.compose.foundation.rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Settings", size = 18f, color = C.Text)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { Button("Close", onClose) }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("Display", Modifier.width(scaledDp(150f)), size = 14f)
                            Choice("Auto", s.themeMode == ThemeMode.AUTO) { a.onEdit { it.copy(themeMode = ThemeMode.AUTO) } }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Choice("Day", s.themeMode == ThemeMode.DAY) { a.onEdit { it.copy(themeMode = ThemeMode.DAY) } }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Choice("Night", s.themeMode == ThemeMode.NIGHT) { a.onEdit { it.copy(themeMode = ThemeMode.NIGHT) } }
                            Spacer(Modifier.width(scaledDp(16f)))
                            Label("now: ${if (night) "Night" else "Day"}  (auto follows sunrise and sunset)", size = 12f, color = C.Warn)
                        }
                        Stepper("Day brightness", s.dayBrightnessPct) { v -> a.onEdit { it.copy(dayBrightnessPct = v) } }
                        Stepper("Night brightness", s.nightBrightnessPct) { v -> a.onEdit { it.copy(nightBrightnessPct = v) } }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!canWriteSettings) {
                                Button("Allow brightness control") { a.onAllowBrightness() }
                                Spacer(Modifier.width(scaledDp(10f)))
                                Label("Without this, brightness only changes while the dashboard is on screen.", size = 12f)
                            } else Label("Brightness control allowed.", size = 12f, color = C.Ok)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("Text size", Modifier.width(scaledDp(150f)), size = 14f)
                            Choice("Small", s.textStep == 0) { a.onEdit { it.copy(textStep = 0) } }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Choice("Medium", s.textStep == 1) { a.onEdit { it.copy(textStep = 1) } }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Choice("Large", s.textStep == 2) { a.onEdit { it.copy(textStep = 2) } }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("Recording", Modifier.width(scaledDp(150f)), size = 14f)
                            Toggle("Auto-record trips", s.autoRecord) { v -> a.onEdit { it.copy(autoRecord = v) } }
                            Spacer(Modifier.width(scaledDp(10f)))
                            Label("Saves a detailed trip file whenever the engine runs (oldest are deleted).", size = 12f)
                        }
                    }
                }
                UnitsCard(s.units) { u -> a.onEdit { it.copy(units = u) } }
                AutoVolumeCard(s.autoVolume) { v -> a.onEdit { it.copy(autoVolume = v.fixed()) } }
                SpeedCalCard(speedCal, speedCalActions)
                VictronCard(victron, victronLink, onSaveVictron)
                UpdateCard(update, updateActions, s.debug)
                BackgroundCard(diag)
                DriveCard(places, auth, drive)
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                        Label("Calibration and connections", size = 13f)
                        Row {
                            Button("Fuel calibration", onFuelCal)
                            Spacer(Modifier.width(scaledDp(10f)))
                            Button("Gear calibration", onGearCal)
                            Spacer(Modifier.width(scaledDp(10f)))
                            Button("Wi-Fi", onWifi)
                            Spacer(Modifier.width(scaledDp(10f)))
                            Button("Phones (Bluetooth)", onPhones)
                            Spacer(Modifier.width(scaledDp(10f)))
                            Button("Fault codes", onFaults)
                        }
                        Label("Everything runs and is saved on this device; nothing has to be uploaded.", size = 12f)
                    }
                }
                if (s.debug) DebugCard(crash, diag, debug) { a.onEdit { it.copy(debug = false) } }
                var taps by remember { mutableStateOf(0) }
                var revealed by remember { mutableStateOf(false) }
                // the repository fields appear further up and push this down: bring the debug card back into view
                LaunchedEffect(revealed) { if (revealed) { kotlinx.coroutines.delay(100); scroll.animateScrollTo(scroll.maxValue); revealed = false } }
                LaunchedEffect(taps) { if (taps > 0) { kotlinx.coroutines.delay(2_000); taps = 0 } }
                Label(
                    "Cruiser Dash ${update.current} · free software under the GNU GPL v3.0, with no warranty · source: github.com/l3ok/cruiser-dash · " +
                        "Toyota and Land Cruiser are Toyota's trademarks; this app is not affiliated with Toyota.",
                    // five quick taps show the debug tools; no ripple, so nothing gives it away
                    Modifier.fillMaxWidth().pointerInput(s.debug) { if (!s.debug) detectTapGestures { if (++taps >= DEBUG_TAPS) { taps = 0; revealed = true; a.onEdit { it.copy(debug = true) } } } },
                    size = 11f,
                )
            }
        }
    }
}
