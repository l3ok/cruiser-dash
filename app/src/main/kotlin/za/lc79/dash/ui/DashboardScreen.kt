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
private const val MEDIA_STRIP_DP = 140f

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
    var mediaForceNow by remember { mutableStateOf(false) }
    if (screen == 10) {
        MediaScreen(mediaNow, mediaSelected, tuneUi, streamUi, spotifyUi, radioUi, mediaActions, twUi, forceNow = mediaForceNow) { screen = 0 }
        androidx.compose.runtime.LaunchedEffect(Unit) { mediaForceNow = false }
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
                        FuelBatteryCard(state.engine, state.battery, history, Modifier.weight(1f).fillMaxWidth(), onTrips = { screen = 6 }) { screen = 2 }
                        NavStrip(nav, navAccess, navActions, Modifier.weight(1f).fillMaxWidth(), connected = navListening) { screen = 7 }
                    }
                    EngineColumn(state.engine, history, Modifier.weight(1f).fillMaxHeight()) {
                        MediaStrip(mediaNow, mediaSelected, mediaActions, Modifier.fillMaxWidth().height(scaledDp(MEDIA_STRIP_DP)), twUi, streamUi, onOpenNow = { mediaForceNow = true; screen = 10 }) { screen = 10 }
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

/** NOW/AVERAGE fuel consumption, in L/100km or (tap to flip) km/L. */
@Composable
private fun FuelMini(label: String, l100: Float?, kmPerL: Boolean) {
    val value = when { l100 == null -> NA; kmPerL -> if (l100 > 0f) f1(100f / l100) else NA; else -> f1(l100) }
    val unit = if (kmPerL) "km/L" else "L/100"
    Column {
        Label(label, size = 10f)
        Row(verticalAlignment = Alignment.Bottom) {
            Num(value, 20f)
            Unit(" $unit", 10f, Modifier.padding(bottom = scaledDp(2f)))
        }
    }
}

/** Fuel range and the 2nd (house) battery side by side in one row — each on its own, they had more detail than fits on this screen. */
@Composable
private fun FuelBatteryCard(e: EngineState?, b: BatteryState?, h: History, modifier: Modifier, onTrips: () -> kotlin.Unit, onClick: () -> kotlin.Unit) {
    val pct = e?.fuelLevelPct
    val fuelLevel = when { pct == null -> Level.Normal; pct < 10 -> Level.Alert; pct < 20 -> Level.Warn; else -> Level.Normal }
    val fuelAlert = fuelLevel == Level.Alert
    val soc = b?.socPct
    val battAlert = soc != null && soc < 20f
    val a = b?.currentA
    var kmPerL by remember { mutableStateOf(false) }
    // Separate cards, so an alert colours only the reading it belongs to.
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
        Card(Modifier.weight(1f).fillMaxHeight().clickable { onClick() }, alert = fuelAlert) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                Row(Modifier.fillMaxWidth()) {
                    Label("FUEL · RANGE", Modifier.weight(1f), color = if (fuelAlert) C.Text else C.Dim)
                    Button("TRIPS") { onTrips() }
                }
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Num(e?.rangeKm?.toString() ?: NA, 40f, levelColor(fuelLevel))
                        Unit(" km", 15f, Modifier.padding(bottom = scaledDp(7f)))
                    }
                    Sparkline(h.l100, 0f, 30f, if (fuelAlert) C.Text else C.Red, Modifier.weight(1f).fillMaxHeight().padding(start = scaledDp(10f)))
                }
                Label(e?.fuelLitres?.let { "${it.toInt()} L · ${pct}%" } ?: NA, size = 11f, color = if (fuelAlert) C.Text else C.Dim)
                // Tap to flip NOW/AVERAGE between L/100km and km/L; FLOW has no per-distance equivalent, so it stays L/h.
                Row(Modifier.fillMaxWidth().clickable { kmPerL = !kmPerL }, horizontalArrangement = Arrangement.SpaceBetween) {
                    FuelMini("NOW", e?.instL100, kmPerL)
                    FuelMini("AVERAGE", e?.avgL100, kmPerL)
                    Column {
                        Label("FLOW", size = 10f)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Num(e?.fuelRateLph?.let { f1(it) } ?: NA, 20f)
                            Unit(" L/h", 10f, Modifier.padding(bottom = scaledDp(2f)))
                        }
                    }
                }
            }
        }
        Card(Modifier.weight(1f).fillMaxHeight(), alert = battAlert) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                Label(if (b != null && soc == null) "2ND BATTERY · NOT SYNCED" else "2ND BATTERY", color = if (battAlert) C.Text else C.Dim)
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        if (b != null && soc == null) {
                            // Shunt reports SoC "n/a" until it has synchronised: show the voltage instead.
                            Num(f1(b.voltage), 36f)
                            Unit(" V", 15f, Modifier.padding(bottom = scaledDp(6f)))
                        } else {
                            Num(soc?.let { String.format(Locale.US, "%.0f", it) } ?: NA, 36f)
                            Unit(" %", 14f, Modifier.padding(bottom = scaledDp(6f)))
                        }
                    }
                    Spacer(Modifier.width(scaledDp(10f)))
                    Num(a?.let { (if (it >= 0) "+" else "−") + f1(kotlin.math.abs(it)) } ?: NA, 26f, if (a != null && a >= 0 && !battAlert) C.Ok else C.Text)
                    Unit(" A", 13f, Modifier.padding(bottom = scaledDp(4f)))
                }
                Label("${b?.voltage?.let { f1(it) } ?: NA} V · ${b?.timeToGoMin?.let { "${it / 60}h${"%02d".format(it % 60)} left" } ?: "—"}", size = 11f)
                SegBar((soc ?: 0f) / 100f, if (soc != null && soc < 50f && !battAlert) C.Warn else if (battAlert) C.Text else C.Red, Modifier.fillMaxWidth().height(scaledDp(8f)), segments = 25)
            }
        }
    }
}

@Composable
private fun EngineColumn(e: EngineState?, h: History, modifier: Modifier, media: @Composable () -> kotlin.Unit = {}) {
    val gap = scaledDp(10f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        // Boost and coolant (the 5-speed manual has no gearbox temperature sender) side by side — the freed height goes to media.
        val gb = e?.coolantC
        val level = when { gb == null -> Level.Normal; gb >= 108 -> Level.Alert; gb >= 102 -> Level.Warn; else -> Level.Normal }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Card(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                    Label("TURBO BOOST")
                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Num(e?.boostKpa?.toString() ?: NA, 40f)
                            Unit(" kPa", 15f, Modifier.padding(bottom = scaledDp(7f)))
                        }
                        Sparkline(h.boost, 0f, 150f, C.Red, Modifier.weight(1f).fillMaxHeight().padding(start = scaledDp(10f)))
                    }
                    SegBar((e?.boostKpa ?: 0) / 150f, C.Red, Modifier.fillMaxWidth().height(scaledDp(8f)), segments = 30, warnFrom = 0.8f)
                }
            }
            Card(Modifier.weight(1f).fillMaxHeight(), alert = level == Level.Alert) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                    Label("COOLANT", color = if (level == Level.Alert) C.Text else C.Dim)
                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Num(gb?.toString() ?: NA, 40f, levelColor(level))
                            Unit(" °C", 15f, Modifier.padding(bottom = scaledDp(7f)))
                        }
                        Sparkline(h.coolant, 50f, 120f, if (level == Level.Alert) C.Text else C.Red, Modifier.weight(1f).fillMaxHeight().padding(start = scaledDp(10f)))
                    }
                }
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
