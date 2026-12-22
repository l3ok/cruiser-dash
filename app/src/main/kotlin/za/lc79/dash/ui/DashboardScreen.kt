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
    phone: za.lc79.dash.phone.PhoneUi = za.lc79.dash.phone.PhoneUi(),
    phoneCfg: za.lc79.dash.phone.PhoneConfig = za.lc79.dash.phone.PhoneConfig(),
    phoneLog: EventLog? = null,
    phoneActions: PhoneActions = PhoneActions(),
    exportUi: za.lc79.dash.media.ExportUi = za.lc79.dash.media.ExportUi(),
    exportActions: ExportActions = ExportActions(),
    volume: za.lc79.dash.audio.VolumeUi = za.lc79.dash.audio.VolumeUi(),
    onVolume: (Boolean) -> kotlin.Unit = {},
    onVolumeShown: () -> kotlin.Unit = {},
    volumeOpen: Boolean = false,
) {
    var screen by remember { mutableStateOf(startScreen) }          // 10 media, 0 dashboard, 1 OBD log, 2 fuel, 3 Wi-Fi, 4 settings, 5 gear calibration, 6 trips, 7 navigation (favourites + holiday), 8 navigation log, 9 fault codes, 11 phones, 12 export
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
        SettingsScreen(settings, night, canWriteSettings, settingsActions, onFuelCal = { screen = 2 }, onGearCal = { screen = 5 }, onWifi = { screen = 3 }, onPhones = { screen = 11 }, onFaults = { screen = 9 }, crash = crash, diag = diag, update = update, updateActions = updateActions, victron = victron, victronLink = state.batteryLink, onSaveVictron = onSaveVictron, places = places, auth = auth, drive = driveActions, speedCal = speedCal, speedCalActions = speedCalActions, debug = DebugActions(onObdLog = { if (log != null) screen = 1 }, onNavLog = { screen = 8 }, onRadioProbe = mediaActions.onProbe, onExportSystem = { screen = 12 }, onReportOnly = mediaActions.onReportOnly, onOpenDevOptions = onOpenDevOptions, radioMessage = radioUi.message)) { screen = 0 }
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
    if (screen == 12) {
        ExportScreen(exportUi, exportActions) { screen = 4 }
        return
    }
    if (screen == 11 && phoneLog != null) {
        PhoneScreen(phone, phoneCfg, wifiCfg.networks.map { it.ssid }, phoneLog, phoneActions) { screen = 0 }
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
                TopStrip(state, bt, trip, wifi, phone, onOpenLog = { if (log != null) screen = 1 }, onOpenWifi = { screen = 3 }, onOpenPhones = { screen = 11 }, onOpenSettings = { screen = 4 }, onToggleTrip = { fuelActions.onTrip(!trip.on) }, updateAvailable = update.available, onOpenFaults = { screen = 9 })
                StatusBanner(state, bt, onBanner)
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                        NavStrip(nav, navAccess, navActions, Modifier.weight(0.85f).fillMaxWidth(), connected = navListening, places = places, pa = placesActions) { screen = 7 }
                        FuelBatteryCard(state.engine, state.battery, history, Modifier.weight(1f).fillMaxWidth(), onTrips = { screen = 6 }, onEcon = {
                            settingsActions.onEdit { it.copy(units = it.units.copy(econ = if (it.units.econ == za.lc79.dash.settings.EconUnit.L100) za.lc79.dash.settings.EconUnit.KML else za.lc79.dash.settings.EconUnit.L100)) }
                        }) { screen = 2 }
                    }
                    EngineColumn(state.engine, history, Modifier.weight(1f).fillMaxHeight()) { m ->
                        MediaStrip(mediaNow, mediaSelected, mediaActions, m, twUi, streamUi, tuneUi, spotifyUi, onOpenNow = { mediaForceNow = true; screen = 10 }) { screen = 10 }
                    }
                }
            }
            VolumeCorner(volume, volumeOpen, onVolume, onVolumeShown, Modifier.align(Alignment.BottomEnd))
        }
    }
}

/** Tap the bottom right corner for the volume; it goes away 3 s after the last tap. */
@Composable
private fun VolumeCorner(v: za.lc79.dash.audio.VolumeUi, open: Boolean, onStep: (Boolean) -> kotlin.Unit, onShown: () -> kotlin.Unit, modifier: Modifier) {
    var shown by remember { mutableStateOf(open) }
    var taps by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(shown, taps) { if (shown) { kotlinx.coroutines.delay(3_000); shown = false } }
    if (!shown) {
        Box(modifier.width(scaledDp(130f)).height(scaledDp(110f)).pointerInput(Unit) { detectTapGestures { shown = true; onShown() } })
        return
    }
    Box(modifier.padding(scaledDp(12f)).clip(RoundedCornerShape(scaledDp(12f))).background(C.Bg)) {
        Card(Modifier.width(scaledDp(330f)).height(scaledDp(100f)).pointerInput(Unit) { detectTapGestures { taps++ } }, padding = 10f) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(12f))) {
                VolumeKey("−") { taps++; onStep(false) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                    Label(if (v.muted) "MUTED" else "VOLUME", size = 12f)
                    Num(v.level?.toString() ?: NA, 34f)
                    SegBar((v.level ?: 0) / za.lc79.dash.audio.MAX_VOLUME.toFloat(), C.Red, Modifier.fillMaxWidth().height(scaledDp(7f)), segments = 15)
                }
                VolumeKey("+") { taps++; onStep(true) }
            }
        }
    }
}

@Composable
private fun VolumeKey(text: String, onClick: () -> kotlin.Unit) {
    Box(Modifier.width(scaledDp(76f)).fillMaxHeight().clip(RoundedCornerShape(scaledDp(10f))).background(C.Track).clickable { onClick() }, contentAlignment = Alignment.Center) { Num(text, 40f) }
}

@Composable
private fun TopStrip(s: DashboardState, bt: BtStatus, trip: TripStatus, wifi: WifiUi, phone: za.lc79.dash.phone.PhoneUi, onOpenLog: () -> kotlin.Unit, onOpenWifi: () -> kotlin.Unit, onOpenPhones: () -> kotlin.Unit, onOpenSettings: () -> kotlin.Unit, onToggleTrip: () -> kotlin.Unit, updateAvailable: Boolean = false, onOpenFaults: () -> kotlin.Unit = {}) {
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
        Inline("SPEED", U.cfg.dist(e?.speedKmh), U.cfg.speedUnit)
        Spacer(Modifier.width(scaledDp(26f)))
        Inline("RPM", e?.rpm?.toString() ?: NA, "")
        Spacer(Modifier.width(scaledDp(26f)))
        Inline("GEAR", e?.gear?.toString() ?: if ((e?.speedKmh ?: 99) < 3) "N" else NA, "")
        // Status dots on top, SET and REC underneath (less clutter, still big touch targets).
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (simLabel != null) { Pill(simLabel, C.Warn); Spacer(Modifier.width(scaledDp(12f))) }
                if (s.engineLink == LinkState.ENGINE_OFF) { Pill("ENGINE OFF", C.Dim); Spacer(Modifier.width(scaledDp(12f))) }
                Dot(phone.batteryPct?.let { "BT $it%" } ?: "BT", if (bt.state != BtState.ON) C.Track else if ((phone.batteryPct ?: 100) <= 20) C.Warn else C.Ok, Modifier.clickable { onOpenPhones() })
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
private fun FuelMini(label: String, value: String, unit: String) {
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
private fun FuelBatteryCard(e: EngineState?, b: BatteryState?, h: History, modifier: Modifier, onTrips: () -> kotlin.Unit, onEcon: () -> kotlin.Unit, onClick: () -> kotlin.Unit) {
    val pct = e?.fuelLevelPct
    val fuelLevel = when { pct == null -> Level.Normal; pct < 10 -> Level.Alert; pct < 20 -> Level.Warn; else -> Level.Normal }
    val fuelAlert = fuelLevel == Level.Alert
    val soc = b?.socPct
    val battAlert = soc != null && soc < 20f
    val a = b?.currentA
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
                        Num(U.cfg.dist(e?.rangeKm), 40f, levelColor(fuelLevel))
                        Unit(" ${U.cfg.distUnit}", 15f, Modifier.padding(bottom = scaledDp(7f)))
                    }
                    Sparkline(h.l100, 0f, 30f, if (fuelAlert) C.Text else C.Red, Modifier.weight(1f).fillMaxHeight().padding(start = scaledDp(10f)))
                }
                Label(e?.fuelLitres?.let { "${it.toInt()} L · ${pct}%" } ?: NA, size = 11f, color = if (fuelAlert) C.Text else C.Dim)
                // Tap to switch L/100km and km/L (same setting as Settings > Units); a flow has no per-distance form.
                Row(Modifier.fillMaxWidth().clickable { onEcon() }, horizontalArrangement = Arrangement.SpaceBetween) {
                    FuelMini("NOW", U.cfg.econ(e?.instL100), U.cfg.econUnit)
                    FuelMini("AVERAGE", U.cfg.econ(e?.avgL100), U.cfg.econUnit)
                    FuelMini("FLOW", e?.fuelRateLph?.let { f1(it) } ?: NA, "L/h")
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
private fun EngineColumn(e: EngineState?, h: History, modifier: Modifier, media: @Composable (Modifier) -> kotlin.Unit = {}) {
    val gap = scaledDp(10f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        media(Modifier.weight(1.6f).fillMaxWidth())
        // Boost and coolant (the 5-speed manual has no gearbox temperature sender) side by side.
        val gb = e?.coolantC
        val level = when { gb == null -> Level.Normal; gb >= 108 -> Level.Alert; gb >= 102 -> Level.Warn; else -> Level.Normal }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            Card(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                    Label("TURBO BOOST")
                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Num(U.cfg.boost(e?.boostKpa), 40f)
                            Unit(" ${U.cfg.pressUnit}", 15f, Modifier.padding(bottom = scaledDp(7f)))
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
                            Num(U.cfg.temp(gb), 40f, levelColor(level))
                            Unit(" ${U.cfg.tempUnit}", 15f, Modifier.padding(bottom = scaledDp(7f)))
                        }
                        Sparkline(h.coolant, 50f, 120f, if (level == Level.Alert) C.Text else C.Red, Modifier.weight(1f).fillMaxHeight().padding(start = scaledDp(10f)))
                    }
                }
            }
        }
        // four compact readings in one row
        Row(Modifier.weight(0.8f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            StatTile("RAIL", U.cfg.rail(e?.fuelRailMpa), U.cfg.railUnit, Modifier.weight(1f).fillMaxHeight(), size = 24f)
            StatTile("ECU", e?.ecuVolts?.let { f1(it) } ?: NA, "V", Modifier.weight(1f).fillMaxHeight(), size = 30f)
            StatTile("LOAD", e?.loadPct?.toString() ?: NA, "%", Modifier.weight(1f).fillMaxHeight(), size = 30f)
            StatTile("INTAKE", U.cfg.temp(e?.intakeC), U.cfg.tempUnit, Modifier.weight(1f).fillMaxHeight(), size = 30f)
        }
    }
}
