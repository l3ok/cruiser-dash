package za.lc79.dash.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import za.lc79.dash.data.ObdLog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import java.util.Locale
import za.lc79.dash.R
import androidx.compose.foundation.clickable
import za.lc79.dash.data.BatteryState
import za.lc79.dash.data.BtState
import za.lc79.dash.data.BtStatus
import za.lc79.dash.data.DashboardState
import za.lc79.dash.data.LinkState
import za.lc79.dash.data.EngineState
import za.lc79.dash.data.FuelInfo
import za.lc79.dash.data.TripMeter
import za.lc79.dash.data.TripStatus
import za.lc79.dash.nav.NavInfo
import za.lc79.dash.settings.AppSettings
import za.lc79.dash.settings.GearCaptureState
import za.lc79.dash.settings.GearTable
import za.lc79.dash.wifi.EventLog
import za.lc79.dash.wifi.NearbyNet
import za.lc79.dash.wifi.WifiConfig
import za.lc79.dash.wifi.WifiUi

private fun f1(x: Float) = String.format(Locale.US, "%.1f", x)
private const val NA = "--"
private const val MEDIA_STRIP_DP = 96f

@Composable
fun DashboardScreen(
    state: DashboardState,
    bt: BtStatus = BtStatus(BtState.ON),
    history: History = rememberHistory(state),
    onBanner: (Banner) -> kotlin.Unit = {},
    log: ObdLog? = null,
    onSendRaw: (String) -> kotlin.Unit = {},
    onExportLog: () -> String? = { null },
    fuel: FuelInfo? = null,
    trip: TripStatus = TripStatus(),
    fuelActions: FuelActions = FuelActions(),
    wifi: WifiUi = WifiUi(),
    wifiCfg: WifiConfig = WifiConfig(),
    wifiLog: EventLog? = null,
    wifiActions: WifiActions = WifiActions(),
    wifiNearby: List<NearbyNet> = emptyList(),
    settings: AppSettings = AppSettings(),
    night: Boolean = false,
    canWriteSettings: Boolean = false,
    settingsActions: SettingsActions = SettingsActions(),
    gearRatios: List<Double> = GearTable.DEFAULT,
    gearCapture: GearCaptureState = GearCaptureState(),
    gearActions: GearActions = GearActions(),
    tripMeters: List<TripMeter> = emptyList(),
    tripActions: TripActions = TripActions(),
    nav: NavInfo = NavInfo(),
    navAccess: Boolean = false,
    navListening: Boolean = true,
    navLog: EventLog? = null,
    navActions: NavActions = NavActions(),
    places: za.lc79.dash.nav.PlacesUi = za.lc79.dash.nav.PlacesUi(),
    placesActions: PlacesActions = PlacesActions(),
    auth: za.lc79.dash.nav.AuthUi = za.lc79.dash.nav.AuthUi(),
    driveActions: DriveActions = DriveActions(),
    victron: za.lc79.dash.settings.VictronConfig = za.lc79.dash.settings.VictronConfig(),
    onSaveVictron: (String, String) -> String? = { _, _ -> null },
    update: za.lc79.dash.update.UpdateUi = za.lc79.dash.update.UpdateUi(),
    updateActions: UpdateActions = UpdateActions(),
    crash: za.lc79.dash.util.CrashSummary = za.lc79.dash.util.CrashSummary(),
    diag: DiagActions = DiagActions(),
    speedCal: za.lc79.dash.settings.SpeedCalUi = za.lc79.dash.settings.SpeedCalUi(),
    speedCalActions: SpeedCalActions = SpeedCalActions(),
    dtc: za.lc79.dash.data.DtcState = za.lc79.dash.data.DtcState(),
    modules: za.lc79.dash.data.ModuleScan = za.lc79.dash.data.ModuleScan(),
    dtcActions: DtcActions = DtcActions(),
    mediaNow: za.lc79.dash.media.NowPlaying = za.lc79.dash.media.NowPlaying(),
    mediaSelected: za.lc79.dash.media.MediaSrc = za.lc79.dash.media.MediaSrc.TUNEIN,
    tuneUi: za.lc79.dash.media.TuneInUi = za.lc79.dash.media.TuneInUi(),
    streamUi: za.lc79.dash.media.StreamUi = za.lc79.dash.media.StreamUi(),
    spotifyUi: za.lc79.dash.media.SpotifyUi = za.lc79.dash.media.SpotifyUi(),
    radioUi: za.lc79.dash.media.RadioUi = za.lc79.dash.media.RadioUi(),
    mediaActions: MediaActions = MediaActions(),
    twUi: za.lc79.dash.media.TwUi = za.lc79.dash.media.TwUi(),
    startScreen: Int = 0,
    onOpenDevOptions: () -> kotlin.Unit = {},
) {
    var screen by remember { mutableStateOf(startScreen) }          // 10 media, 0 dashboard, 1 OBD log, 2 fuel, 3 Wi-Fi, 4 settings, 5 gear calibration, 6 trips, 7 navigation (favourites + holiday), 8 navigation log, 9 fault codes
    if (screen == 10) {
        MediaScreen(mediaNow, mediaSelected, tuneUi, streamUi, spotifyUi, radioUi, mediaActions, twUi) { screen = 0 }
        return
    }
    if (screen == 1 && log != null) {
        LogScreen(log, state.engine, onSendRaw, onExportLog) { screen = 0 }
        return
    }
    if (screen == 2) {
        FuelScreen(state.engine, fuel, trip, fuelActions) { screen = 0 }
        return
    }
    if (screen == 4) {
        SettingsScreen(settings, night, canWriteSettings, settingsActions, onFuelCal = { screen = 2 }, onGearCal = { screen = 5 }, onWifi = { screen = 3 }, onFaults = { screen = 9 }, crash = crash, diag = diag, update = update, updateActions = updateActions, victron = victron, victronLink = state.batteryLink, onSaveVictron = onSaveVictron, places = places, auth = auth, drive = driveActions, speedCal = speedCal, speedCalActions = speedCalActions, debug = DebugActions(onObdLog = { if (log != null) screen = 1 }, onNavLog = { screen = 8 }, onRadioProbe = mediaActions.onProbe, onExportSystem = mediaActions.onExportTuner, onReportOnly = mediaActions.onReportOnly, onOpenDevOptions = onOpenDevOptions, radioMessage = radioUi.message)) { screen = 0 }
        return
    }
    if (screen == 7) {
        PlacesScreen(places, placesActions, onOpenMaps = navActions.onOpenMaps, onLog = { screen = 8 }, onSettings = { screen = 4 }) { screen = 0 }
        return
    }
    if (screen == 9) {
        DtcScreen(dtc, dtcActions, modules) { screen = 0 }
        return
    }
    if (screen == 8 && navLog != null) {
        NavScreen(nav, navAccess, navLog, navActions, navListening) { screen = 7 }
        return
    }
    if (screen == 6) {
        TripScreen(tripMeters, tripActions) { screen = 0 }
        return
    }
    if (screen == 5) {
        GearScreen(state.engine, gearRatios, gearCapture, gearActions) { screen = 0 }
        return
    }
    if (screen == 3 && wifiLog != null) {
        WifiScreen(wifi, wifiCfg, wifiLog, wifiActions, wifiNearby) { screen = 0 }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            val gap = scaledDp(10f)
            Column(
                Modifier.fillMaxSize().padding(scaledDp(12f)),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                TopStrip(state, bt, trip, wifi, onOpenLog = { if (log != null) screen = 1 }, onOpenWifi = { screen = 3 }, onOpenSettings = { screen = 4 }, onToggleTrip = { fuelActions.onTrip(!trip.on) }, updateAvailable = update.available, onOpenFaults = { screen = 9 })
                StatusBanner(state, bt, onBanner)
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                        FuelCard(state.engine, history, Modifier.weight(1.1f).fillMaxWidth(), onTrips = { screen = 6 }) { screen = 2 }
                        NavStrip(nav, navAccess, navActions, Modifier.fillMaxWidth(), connected = navListening) { screen = 7 }
                        BatteryCard(state.battery, Modifier.weight(0.9f).fillMaxWidth())
                    }
                    EngineColumn(state.engine, history, Modifier.weight(1f).fillMaxHeight()) {
                        MediaStrip(mediaNow, mediaSelected, mediaActions, Modifier.fillMaxWidth().height(scaledDp(MEDIA_STRIP_DP)), twUi, streamUi) { screen = 10 }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopStrip(s: DashboardState, bt: BtStatus, trip: TripStatus, wifi: WifiUi, onOpenLog: () -> kotlin.Unit, onOpenWifi: () -> kotlin.Unit, onOpenSettings: () -> kotlin.Unit, onToggleTrip: () -> kotlin.Unit, updateAvailable: Boolean = false, onOpenFaults: () -> kotlin.Unit = {}) {
    val e = s.engine
    val simLabel = when {
        s.engineLink == LinkState.SIM && s.batteryLink == LinkState.SIM -> "SIM"
        s.engineLink == LinkState.SIM -> "ENGINE SIM"
        s.batteryLink == LinkState.SIM -> "BATTERY SIM"
        else -> null
    }
    Row(Modifier.fillMaxWidth().height(scaledDp(72f)), verticalAlignment = Alignment.CenterVertically) {
        Image(
            painterResource(R.drawable.logo), "Toyota Land Cruiser",
            Modifier.height(scaledDp(40f)).pointerInput(Unit) { detectTapGestures(onLongPress = { onOpenLog() }, onTap = { onOpenSettings() }) },
        )
        Spacer(Modifier.width(scaledDp(30f)))
        Inline("SPEED", e?.speedKmh?.toString() ?: NA, "km/h")
        Spacer(Modifier.width(scaledDp(26f)))
        Inline("RPM", e?.rpm?.toString() ?: NA, "")
        Spacer(Modifier.width(scaledDp(26f)))
        Inline("GEAR", e?.gear?.toString() ?: if ((e?.speedKmh ?: 99) < 3) "N" else NA, "")
        // Status dots on top, SET and REC underneath (less clutter, still big touch targets).
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (simLabel != null) { Pill(simLabel, C.Warn); Spacer(Modifier.width(scaledDp(12f))) }
                if (s.engineLink == LinkState.ENGINE_OFF) { Pill("ENGINE OFF", C.Dim); Spacer(Modifier.width(scaledDp(12f))) }
                Dot("BT", if (bt.state == BtState.ON) C.Ok else C.Track)
                Spacer(Modifier.width(scaledDp(12f)))
                Dot("OBD", linkColor(s.engineLink), Modifier.clickable { onOpenLog() })
                Spacer(Modifier.width(scaledDp(12f)))
                Dot("VICTRON", linkColor(s.batteryLink), Modifier.clickable { onOpenLog() })
                Spacer(Modifier.width(scaledDp(12f)))
                Dot("WIFI", phaseColor(wifi.phase), Modifier.clickable { onOpenWifi() })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val recText = if (trip.on) "● REC ${trip.elapsedMs / 60_000}:${"%02d".format(trip.elapsedMs / 1000 % 60)} · ${trip.rows}" else "REC"
                if (e?.milOn == true) {
                    Box(Modifier.clickable { onOpenFaults() }.padding(horizontal = scaledDp(6f), vertical = scaledDp(3f))) {
                        Pill("CHECK ENGINE" + (e.dtcCount?.takeIf { it > 0 }?.let { " $it" } ?: ""), C.Danger)
                    }
                    Spacer(Modifier.width(scaledDp(4f)))
                }
                Box(Modifier.clickable { onOpenSettings() }.padding(horizontal = scaledDp(6f), vertical = scaledDp(3f))) { Pill(if (updateAvailable) "UPDATE" else "SET", if (updateAvailable) C.Warn else C.Dim) }
                Spacer(Modifier.width(scaledDp(4f)))
                // Generous touch target: this is tapped on the move.
                Box(Modifier.clickable { onToggleTrip() }.padding(horizontal = scaledDp(6f), vertical = scaledDp(3f))) {
                    Pill(recText, if (trip.on) C.Danger else C.Dim)
                }
            }
        }
    }
}

private fun linkColor(l: LinkState) = when (l) {
    LinkState.LIVE -> C.Ok
    LinkState.SIM, LinkState.SCANNING, LinkState.CONNECTING -> C.Warn
    LinkState.ENGINE_OFF -> C.Dim
    LinkState.NO_SIGNAL, LinkState.WRONG_KEY, LinkState.LOCATION_OFF, LinkState.NO_PERMISSION, LinkState.NOT_PAIRED -> C.Danger
    LinkState.OFF -> C.Track
}

@Composable
private fun Inline(label: String, value: String, unit: String, color: Color = C.Text) {
    Column {
        Label(label, size = 13f)
        Row(verticalAlignment = Alignment.Bottom) {
            Num(value, 34f, color)
            if (unit.isNotEmpty()) Unit(" $unit", 14f, Modifier.padding(bottom = scaledDp(5f)))
        }
    }
}

enum class Banner { BLUETOOTH, PERMISSION, LOCATION, BT_SETTINGS }

@Composable
private fun StatusBanner(s: DashboardState, bt: BtStatus, onTap: (Banner) -> kotlin.Unit) {
    val (msg, kind) = when {
        bt.state == BtState.UNSUPPORTED -> "NO BLUETOOTH ADAPTER FOUND" to Banner.BLUETOOTH
        bt.state == BtState.NO_PERMISSION -> "BLUETOOTH PERMISSION NEEDED · TAP TO ALLOW" to Banner.PERMISSION
        bt.state == BtState.OFF -> "BLUETOOTH IS OFF · RETRYING (${bt.attempts}) · TAP TO ENABLE" to Banner.BLUETOOTH
        bt.state == BtState.TURNING_ON -> "BLUETOOTH STARTING…" to Banner.BLUETOOTH
        s.engineLink == LinkState.NOT_PAIRED -> "OBD DONGLE NOT PAIRED · PAIR \"OBDII\" IN BLUETOOTH SETTINGS · TAP" to Banner.BT_SETTINGS
        s.batteryLink == LinkState.NO_PERMISSION -> "ALLOW LOCATION PERMISSION (NEEDED FOR BLUETOOTH SCAN) · TAP" to Banner.PERMISSION
        s.batteryLink == LinkState.LOCATION_OFF -> "LOCATION IS OFF (NEEDED TO SCAN FOR THE SHUNT) · TAP TO TURN ON" to Banner.LOCATION
        s.batteryLink == LinkState.WRONG_KEY -> "SHUNT KEY MISMATCH · RE-COPY THE KEY FROM VICTRONCONNECT" to Banner.BLUETOOTH
        s.batteryLink == LinkState.NO_SIGNAL -> "NO SIGNAL FROM SHUNT · CHECK INSTANT READOUT IS ON" to Banner.BLUETOOTH
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(scaledDp(8f))).background(C.Danger.copy(alpha = 0.85f))
            .clickable { onTap(kind) }.padding(vertical = scaledDp(5f)),
        horizontalArrangement = Arrangement.Center,
    ) { Label(msg, size = 14f, color = C.Text) }
}

@Composable
private fun FuelCard(e: EngineState?, h: History, modifier: Modifier, onTrips: () -> kotlin.Unit, onClick: () -> kotlin.Unit) {
    val pct = e?.fuelLevelPct
    val level = when { pct == null -> Level.Normal; pct < 10 -> Level.Alert; pct < 20 -> Level.Warn; else -> Level.Normal }
    val alert = level == Level.Alert
    Card(modifier.clickable { onClick() }, alert = alert) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
            Row(Modifier.fillMaxWidth()) {
                Label("FUEL · RANGE", Modifier.weight(1f), color = if (alert) C.Text else C.Dim)
                Label(e?.fuelLitres?.let { "${it.toInt()} L · ${pct}%" } ?: NA, color = if (alert) C.Text else C.Dim)
            }
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Num(e?.rangeKm?.toString() ?: NA, 54f, levelColor(level))
                    Unit(" km", 20f, Modifier.padding(bottom = scaledDp(14f)))
                }
                Sparkline(
                    h.l100, 0f, 30f, if (alert) C.Text else C.Red,
                    Modifier.weight(1f).fillMaxHeight().padding(start = scaledDp(14f)),
                )
            }
            SegBar(
                (pct ?: 0) / 100f, if (level == Level.Warn) C.Warn else if (alert) C.Text else C.Red,
                Modifier.fillMaxWidth().height(scaledDp(12f)), segments = 25,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Mini("NOW", e?.instL100?.let { f1(it) } ?: NA, "L/100", Modifier.weight(1f))
                Mini("AVERAGE", e?.avgL100?.let { f1(it) } ?: NA, "L/100", Modifier.weight(1f))
                Mini("FLOW", e?.fuelRateLph?.let { f1(it) } ?: NA, "L/h", Modifier.weight(1f))
                // Trip 1 / Trip 2 live behind this button (opens the TRIPS screen with a reset for each)
                Box(Modifier.weight(0.8f), contentAlignment = Alignment.CenterEnd) {
                    Button("TRIPS") { onTrips() }
                }
            }
        }
    }
}

@Composable
private fun BatteryCard(b: BatteryState?, modifier: Modifier) {
    val soc = b?.socPct
    val alert = soc != null && soc < 20f
    val fg = if (alert) C.Text else C.Red
    val a = b?.currentA
    Card(modifier, alert = alert) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
            Label(if (b != null && soc == null) "2ND BATTERY · SOC NOT SYNCED" else "2ND BATTERY", color = if (alert) C.Text else C.Dim)
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                    if (b != null && soc == null) {
                        // Shunt reports SoC "n/a" until it has synchronised: show the voltage instead.
                        Num(f1(b.voltage), 38f)
                        Unit(" V", 18f, Modifier.padding(bottom = scaledDp(9f)))
                    } else {
                        Num(soc?.let { String.format(Locale.US, "%.0f", it) } ?: NA, 38f)
                        Unit(" %", 16f, Modifier.padding(bottom = scaledDp(7f)))
                    }
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Num(
                        a?.let { (if (it >= 0) "+" else "−") + f1(kotlin.math.abs(it)) } ?: NA, 32f,
                        if (a != null && a >= 0 && !alert) C.Ok else C.Text,
                    )
                    Unit(" A", 16f, Modifier.padding(bottom = scaledDp(6f)))
                }
            }
            SegBar(
                (soc ?: 0f) / 100f, if (soc != null && soc < 50f && !alert) C.Warn else fg,
                Modifier.fillMaxWidth().height(scaledDp(10f)), segments = 25,
            )
            Row(Modifier.fillMaxWidth()) {
                Mini("VOLTS", b?.voltage?.let { f1(it) } ?: NA, "V", Modifier.weight(1f))
                Mini("USED", b?.consumedAh?.let { f1(-it) } ?: NA, "Ah", Modifier.weight(1f))
                Mini("LEFT", b?.timeToGoMin?.let { "${it / 60}h${"%02d".format(it % 60)}" } ?: "—", "", Modifier.weight(1f))
                if (b?.tempC == null && b?.auxVolts != null) Mini("AUX", f1(b.auxVolts), "V", Modifier.weight(1f))
                else Mini("TEMP", b?.tempC?.toString() ?: NA, "°C", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Mini(label: String, value: String, unit: String, modifier: Modifier) {
    Column(modifier) {
        Label(label, size = 11f)
        Row(verticalAlignment = Alignment.Bottom) {
            Num(value, 26f)
            if (unit.isNotEmpty()) Unit(" $unit", 12f, Modifier.padding(bottom = scaledDp(4f)))
        }
    }
}

@Composable
private fun EngineColumn(e: EngineState?, h: History, modifier: Modifier, media: @Composable () -> kotlin.Unit = {}) {
    val gap = scaledDp(10f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        // Boost
        Card(Modifier.weight(1.35f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
                Label("TURBO BOOST")
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Num(e?.boostKpa?.toString() ?: NA, 56f)
                        Unit(" kPa", 18f, Modifier.padding(bottom = scaledDp(10f)))
                    }
                    Sparkline(h.boost, 0f, 150f, C.Red, Modifier.weight(1f).fillMaxHeight().padding(start = scaledDp(14f)))
                }
                SegBar(
                    (e?.boostKpa ?: 0) / 150f, C.Red,
                    Modifier.fillMaxWidth().height(scaledDp(12f)), segments = 30, warnFrom = 0.8f,
                )
            }
        }
        // Coolant (the 5-speed manual has no gearbox temperature sender)
        val gb = e?.coolantC
        val level = when { gb == null -> Level.Normal; gb >= 108 -> Level.Alert; gb >= 102 -> Level.Warn; else -> Level.Normal }
        Card(Modifier.weight(1f).fillMaxWidth(), alert = level == Level.Alert) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Label("COOLANT", color = if (level == Level.Alert) C.Text else C.Dim)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Num(gb?.toString() ?: NA, 46f, levelColor(level))
                        Unit(" °C", 16f, Modifier.padding(bottom = scaledDp(7f)))
                    }
                }
                Sparkline(
                    h.coolant, 50f, 120f, if (level == Level.Alert) C.Text else C.Red,
                    Modifier.weight(1f).fillMaxHeight().padding(start = scaledDp(14f)),
                )
            }
        }
        media()
        // four compact readings in one row (frees the height the media strip needs)
        Row(Modifier.weight(0.95f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            StatTile("RAIL", e?.fuelRailMpa?.let { f1(it) } ?: NA, "MPa", Modifier.weight(1f).fillMaxHeight(), size = 30f)
            StatTile("ECU", e?.ecuVolts?.let { f1(it) } ?: NA, "V", Modifier.weight(1f).fillMaxHeight(), size = 30f)
            StatTile("LOAD", e?.loadPct?.toString() ?: NA, "%", Modifier.weight(1f).fillMaxHeight(), size = 30f)
            StatTile("INTAKE", e?.intakeC?.toString() ?: NA, "°C", Modifier.weight(1f).fillMaxHeight(), size = 30f)
        }
    }
}
