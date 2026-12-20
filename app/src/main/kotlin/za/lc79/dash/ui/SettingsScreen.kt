package za.lc79.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import za.lc79.dash.settings.AppSettings
import za.lc79.dash.settings.ThemeMode

class SettingsActions(
    val onEdit: ((AppSettings) -> AppSettings) -> kotlin.Unit = {},
    val onAllowBrightness: () -> kotlin.Unit = {},
)

@Composable
internal fun Choice(text: String, selected: Boolean, onClick: () -> kotlin.Unit) {
    Text(
        text, color = if (selected) C.Text else C.Dim, fontSize = scaledSp(14f), fontFamily = Cond,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .border(1.dp, if (selected) C.Red else C.Border, RoundedCornerShape(50))
            .background(if (selected) C.Red.copy(alpha = 0.22f) else Color.Transparent)
            .clickable { onClick() }.padding(horizontal = scaledDp(18f), vertical = scaledDp(8f)),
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

/** Display, brightness, text size, recording, plus shortcuts to the calibration screens. Tap the logo to open. */
@Composable
fun SettingsScreen(
    s: AppSettings, night: Boolean, canWriteSettings: Boolean, a: SettingsActions,
    onFuelCal: () -> kotlin.Unit, onGearCal: () -> kotlin.Unit, onWifi: () -> kotlin.Unit, onFaults: () -> kotlin.Unit = {},
    crash: za.lc79.dash.util.CrashSummary = za.lc79.dash.util.CrashSummary(), diag: DiagActions = DiagActions(),
    update: za.lc79.dash.update.UpdateUi = za.lc79.dash.update.UpdateUi(), updateActions: UpdateActions = UpdateActions(),
    victron: za.lc79.dash.settings.VictronConfig = za.lc79.dash.settings.VictronConfig(), victronLink: za.lc79.dash.data.LinkState = za.lc79.dash.data.LinkState.OFF,
    onSaveVictron: (String, String) -> String? = { _, _ -> null },
    places: za.lc79.dash.nav.PlacesUi = za.lc79.dash.nav.PlacesUi(), auth: za.lc79.dash.nav.AuthUi = za.lc79.dash.nav.AuthUi(), drive: DriveActions = DriveActions(),
    speedCal: za.lc79.dash.settings.SpeedCalUi = za.lc79.dash.settings.SpeedCalUi(), speedCalActions: SpeedCalActions = SpeedCalActions(),
    debug: DebugActions = DebugActions(),
    onClose: () -> kotlin.Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("SETTINGS", size = 18f, color = C.Text)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { Button("CLOSE", onClose) }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("DISPLAY", Modifier.width(scaledDp(150f)), size = 14f)
                            Choice("AUTO", s.themeMode == ThemeMode.AUTO) { a.onEdit { it.copy(themeMode = ThemeMode.AUTO) } }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Choice("DAY", s.themeMode == ThemeMode.DAY) { a.onEdit { it.copy(themeMode = ThemeMode.DAY) } }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Choice("NIGHT", s.themeMode == ThemeMode.NIGHT) { a.onEdit { it.copy(themeMode = ThemeMode.NIGHT) } }
                            Spacer(Modifier.width(scaledDp(16f)))
                            Label("now: ${if (night) "NIGHT" else "DAY"}  (auto follows sunrise and sunset)", size = 12f, color = C.Warn)
                        }
                        Stepper("DAY BRIGHTNESS", s.dayBrightnessPct) { v -> a.onEdit { it.copy(dayBrightnessPct = v) } }
                        Stepper("NIGHT BRIGHTNESS", s.nightBrightnessPct) { v -> a.onEdit { it.copy(nightBrightnessPct = v) } }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!canWriteSettings) {
                                Button("ALLOW BRIGHTNESS CONTROL") { a.onAllowBrightness() }
                                Spacer(Modifier.width(scaledDp(10f)))
                                Label("Without this, brightness only changes while the dashboard is on screen.", size = 12f)
                            } else Label("Brightness control allowed.", size = 12f, color = C.Ok)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("TEXT SIZE", Modifier.width(scaledDp(150f)), size = 14f)
                            Choice("SMALL", s.textStep == 0) { a.onEdit { it.copy(textStep = 0) } }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Choice("MEDIUM", s.textStep == 1) { a.onEdit { it.copy(textStep = 1) } }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Choice("LARGE", s.textStep == 2) { a.onEdit { it.copy(textStep = 2) } }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("RECORDING", Modifier.width(scaledDp(150f)), size = 14f)
                            Toggle("AUTO-RECORD TRIPS", s.autoRecord) { v -> a.onEdit { it.copy(autoRecord = v) } }
                            Spacer(Modifier.width(scaledDp(10f)))
                            Label("Saves a detailed trip file whenever the engine runs (oldest are deleted).", size = 12f)
                        }
                    }
                }
                SpeedCalCard(speedCal, speedCalActions)
                VictronCard(victron, victronLink, onSaveVictron)
                UpdateCard(update, updateActions)
                BackgroundCard(diag)
                DriveCard(places, auth, drive)
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                        Label("CALIBRATION AND CONNECTIONS", size = 13f)
                        Row {
                            Button("FUEL CALIBRATION", onFuelCal)
                            Spacer(Modifier.width(scaledDp(10f)))
                            Button("GEAR CALIBRATION", onGearCal)
                            Spacer(Modifier.width(scaledDp(10f)))
                            Button("WI-FI", onWifi)
                            Spacer(Modifier.width(scaledDp(10f)))
                            Button("FAULT CODES", onFaults)
                        }
                        Label("Everything runs and is saved on this device; nothing has to be uploaded.", size = 12f)
                    }
                }
                DebugCard(crash, diag, debug)
                Label(
                    "Cruiser Dash ${update.current} · free software under the GNU GPL v3.0, with no warranty · source: github.com/l3ok/cruiser-dash · " +
                        "Toyota and Land Cruiser are Toyota's trademarks; this app is not affiliated with Toyota.",
                    Modifier.fillMaxWidth(), size = 11f,
                )
            }
        }
    }
}
