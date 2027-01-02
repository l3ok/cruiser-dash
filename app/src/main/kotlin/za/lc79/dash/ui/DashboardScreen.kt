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
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

/** Tiles that turn into a graph when tapped. */
enum class Graph { FUEL, BOOST, COOLANT }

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
    eqUi: za.lc79.dash.audio.EqUi = za.lc79.dash.audio.EqUi(),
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
    graphsOpen: Set<Graph> = emptySet(),
    onCamera: (() -> kotlin.Unit)? = null,
) {
    var graphs by remember { mutableStateOf(graphsOpen) }           // tiles that show their last two minutes; kept here so other screens do not reset it
    val onGraph: (Graph) -> kotlin.Unit = { graphs = if (it in graphs) graphs - it else graphs + it }
    var screen by remember { mutableStateOf(startScreen) }          // 10 media, 0 dashboard, 1 OBD log, 2 fuel, 3 Wi-Fi, 4 settings, 5 gear calibration, 6 trips, 7 navigation (favourites + holiday), 8 navigation log, 9 fault codes, 11 phones, 12 export
    var mediaForceNow by remember { mutableStateOf(false) }
    if (screen == 10) {
        MediaScreen(mediaNow, mediaSelected, tuneUi, streamUi, spotifyUi, radioUi, mediaActions, twUi, forceNow = mediaForceNow, eq = eqUi) { screen = 0 }
        androidx.compose.runtime.LaunchedEffect(Unit) { mediaForceNow = false }
        return
    }
    if (screen == 1 && log != null) {
        LogScreen(log, state.engine, onSendRaw, onExportLog) { screen = 0 }
        return
    }
    if (screen == 2) {
        FuelScreen(state.engine, fuel, trip, fuelActions, debug = settings.debug) { screen = 0 }
        return
    }
    if (screen == 4) {
        SettingsScreen(settings, night, canWriteSettings, settingsActions, onFuelCal = { screen = 2 }, onGearCal = { screen = 5 }, onWifi = { screen = 3 }, onPhones = { screen = 11 }, onFaults = { screen = 9 }, crash = crash, diag = diag, update = update, updateActions = updateActions, victron = victron, victronLink = state.batteryLink, onSaveVictron = onSaveVictron, places = places, auth = auth, drive = driveActions, speedCal = speedCal, speedCalActions = speedCalActions, debug = DebugActions(onObdLog = { if (log != null) screen = 1 }, onNavLog = { screen = 8 }, onRadioProbe = mediaActions.onProbe, onExportSystem = { screen = 12 }, onReportOnly = mediaActions.onReportOnly, onOpenDevOptions = onOpenDevOptions, radioMessage = radioUi.message)) { screen = 0 }
        return
    }
    if (screen == 7) {
        PlacesScreen(places, placesActions, onOpenMaps = navActions.onOpenMaps, onLog = if (settings.debug) ({ screen = 8 }) else null, onSettings = { screen = 4 }) { screen = 0 }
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
        PhoneScreen(phone, phoneCfg, wifiCfg.networks.map { it.ssid }, phoneLog, phoneActions, debug = settings.debug) { screen = 0 }
        return
    }
    if (screen == 3 && wifiLog != null) {
        WifiScreen(wifi, wifiCfg, wifiLog, wifiActions, wifiNearby, debug = settings.debug) { screen = 0 }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().screenBg()) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            val gap = scaledDp(10f)
            Column(
                Modifier.fillMaxSize().padding(scaledDp(12f)),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                TopStrip(state, bt, trip, wifi, phone, onOpenLog = if (settings.debug && log != null) ({ screen = 1 }) else null, onOpenWifi = { screen = 3 }, onOpenPhones = { screen = 11 }, onOpenSettings = { screen = 4 }, onToggleTrip = { fuelActions.onTrip(!trip.on) }, updateAvailable = update.available, onOpenFaults = { screen = 9 }, onCamera = onCamera)
                StatusBanner(state, bt, onBanner)
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                        NavStrip(nav, navAccess, navActions, Modifier.weight(0.85f).fillMaxWidth(), connected = navListening, places = places, pa = placesActions) { screen = 7 }
                        FuelBatteryCard(state.engine, state.battery, history, Modifier.weight(1f).fillMaxWidth(), graph = Graph.FUEL in graphs, onGraph = { onGraph(Graph.FUEL) }, onTrips = { screen = 6 }, onEcon = {
                            settingsActions.onEdit { it.copy(units = it.units.copy(econ = if (it.units.econ == za.lc79.dash.settings.EconUnit.L100) za.lc79.dash.settings.EconUnit.KML else za.lc79.dash.settings.EconUnit.L100)) }
                        }) { screen = 2 }
                    }
                    EngineColumn(state.engine, history, Modifier.weight(1f).fillMaxHeight(), graphs, onGraph) { m ->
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
    Box(modifier.padding(scaledDp(12f)).clip(RoundedCornerShape(scaledDp(18f))).background(C.Bg)) {
        Card(Modifier.width(scaledDp(330f)).height(scaledDp(100f)).pointerInput(Unit) { detectTapGestures { taps++ } }, padding = 10f) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(12f))) {
                VolumeKey("−") { taps++; onStep(false) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                    Label(if (v.muted) "Muted" else "Volume", size = 12f)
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
    Box(Modifier.width(scaledDp(76f)).fillMaxHeight().key(shape = RoundedCornerShape(scaledDp(14f))).clickable { onClick() }, contentAlignment = Alignment.Center) { Num(text, 40f) }
}

@Composable
private fun TopStrip(s: DashboardState, bt: BtStatus, trip: TripStatus, wifi: WifiUi, phone: za.lc79.dash.phone.PhoneUi, onOpenLog: (() -> kotlin.Unit)?, onOpenWifi: () -> kotlin.Unit, onOpenPhones: () -> kotlin.Unit, onOpenSettings: () -> kotlin.Unit, onToggleTrip: () -> kotlin.Unit, updateAvailable: Boolean = false, onOpenFaults: () -> kotlin.Unit = {}, onCamera: (() -> kotlin.Unit)? = null) {
    val e = s.engine
    val simLabel = when {
        s.engineLink == LinkState.SIM && s.batteryLink == LinkState.SIM -> "Sim"
        s.engineLink == LinkState.SIM -> "Engine sim"
        s.batteryLink == LinkState.SIM -> "Battery sim"
        else -> null
    }
    Row(Modifier.fillMaxWidth().height(scaledDp(72f)), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.fillMaxHeight().pointerInput(onOpenLog != null) { detectTapGestures(onLongPress = onOpenLog?.let { f -> { _ -> f() } }, onTap = { onOpenSettings() }) },
            contentAlignment = Alignment.Center,
        ) { Image(painterResource(R.drawable.logo), "Toyota Land Cruiser", Modifier.width(scaledDp(if (trip.on) 200f else 228f)))
            if (updateAvailable && onCamera != null) UpdateBadge(Modifier.align(Alignment.BottomCenter))
        }
        Box(Modifier.width(scaledDp(168f)).padding(horizontal = scaledDp(12f)), contentAlignment = Alignment.Center) {
            Reading(U.cfg.dist(e?.speedKmh), U.cfg.speedUnit, 55f)
        }
        Box(Modifier.size(scaledDp(48f), scaledDp(56f)).key(on = e != null, shape = RoundedCornerShape(scaledDp(15f))), contentAlignment = Alignment.Center) {
            Num(e?.gear?.toString() ?: if ((e?.speedKmh ?: 99) < 3) "N" else "–", 33f, if (e != null) C.OnRed else C.Dim, Modifier.fit(), androidx.compose.ui.text.font.FontWeight.Medium)
        }
        Column(Modifier.weight(1f).clickable(enabled = e?.milOn == true) { onOpenFaults() }.padding(horizontal = scaledDp(16f)), verticalArrangement = Arrangement.spacedBy(scaledDp(3f))) {
            RevRibbon(e?.rpm, Modifier.fillMaxWidth().height(scaledDp(38f)))
            Row(Modifier.fillMaxWidth().height(scaledDp(25f)), verticalAlignment = Alignment.CenterVertically) {
                Reading(e?.rpm?.toString() ?: NA, "rpm", 18f)
                // What needs attention sits next to the revs; it shrinks rather than pushing anything out.
                Box(Modifier.weight(1f).padding(start = scaledDp(8f)), contentAlignment = Alignment.CenterEnd) {
                    Row(Modifier.fit(), horizontalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
                        if (simLabel != null) Pill(simLabel, C.Warn)
                        if (s.engineLink == LinkState.ENGINE_OFF) Pill("Engine off", C.Dim)
                        if (e?.milOn == true) Pill("Check engine" + (e.dtcCount?.takeIf { it > 0 }?.let { " $it" } ?: ""), C.Danger)
                    }
                }
            }
        }
        Column {
            StatusIcon(Icon.BT, phone.batteryPct?.let { "$it%" } ?: "Phone", if (bt.state != BtState.ON) C.Border else if ((phone.batteryPct ?: 100) <= 20) C.Warn else C.Ok, onOpenPhones)
            StatusIcon(Icon.WIFI, "Wi-Fi", phaseColor(wifi.phase), onOpenWifi)
        }
        Column {
            StatusIcon(Icon.OBD, "OBD", linkColor(s.engineLink), onOpenLog ?: onOpenFaults)
            StatusIcon(Icon.SHUNT, "Shunt", linkColor(s.batteryLink), onOpenLog ?: onOpenSettings)
        }
        Spacer(Modifier.width(scaledDp(6f)))
        // Big enough to hit on the move.
        if (trip.on) Row(
            Modifier.height(scaledDp(48f)).key(on = true).clickable { onToggleTrip() }.padding(horizontal = scaledDp(12f)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f)),
        ) {
            Box(Modifier.size(scaledDp(13f)).clip(RoundedCornerShape(scaledDp(3f))).background(C.OnRed))
            Column {
                Num("${trip.elapsedMs / 60_000}:${"%02d".format(trip.elapsedMs / 1000 % 60)}", 14f, C.OnRed)
                Label("${trip.rows}", size = 10f, color = C.OnRed)
            }
        } else RoundKey("Record trip", onToggleTrip) { Box(Modifier.size(scaledDp(17f)).clip(RoundedCornerShape(50)).background(C.Red)) }
        Spacer(Modifier.width(scaledDp(9f)))
        // Settings also opens from the logo, so a radio with a camera screen gets the camera here instead.
        if (onCamera != null) RoundKey("Rear camera", onCamera) { LineIcon(Icon.CAMERA, C.Text, 23f) }
        else Box {
            RoundKey("Settings", onOpenSettings) { LineIcon(Icon.GEAR, if (updateAvailable) C.Warn else C.Text, 23f) }
            if (updateAvailable) UpdateBadge(Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun UpdateBadge(modifier: Modifier) =
    Box(modifier.clip(RoundedCornerShape(50)).background(C.Warn).padding(horizontal = scaledDp(5f))) { Label("Update", size = 8.5f, color = if (C.day) Color.White else Color.Black) }

@Composable
private fun RoundKey(name: String, onClick: () -> kotlin.Unit, content: @Composable () -> kotlin.Unit) {
    Box(Modifier.size(scaledDp(48f)).key().then(if (C.day) Modifier.background(C.CardFill) else Modifier).semantics { contentDescription = name }.clickable { onClick() }, contentAlignment = Alignment.Center) { content() }
}

/** Connection state: the colour of the icon says how it is, a tap opens its screen. */
@Composable
private fun StatusIcon(icon: Icon, text: String, color: Color, onClick: () -> kotlin.Unit) {
    Row(
        Modifier.width(scaledDp(68f)).height(scaledDp(34f)).clip(RoundedCornerShape(scaledDp(10f))).clickable { onClick() }.padding(horizontal = scaledDp(3f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(5f)),
    ) { LineIcon(icon, color, 18f); Label(text, Modifier.fit(), size = 11.7f) }
}

private const val RPM_FULL = 4600f
private const val REV_BARS = 30
private const val REV_RED = 26

/** Engine speed as rising bars; the last four are the red zone. */
@Composable
private fun RevRibbon(rpm: Int?, modifier: Modifier) {
    val f by androidx.compose.animation.core.animateFloatAsState(((rpm ?: 0) / RPM_FULL).coerceIn(0f, 1f), androidx.compose.animation.core.tween(200), label = "rpm")
    androidx.compose.foundation.Canvas(modifier) {
        val step = size.width / (REV_BARS - 0.34f); val w = step * 0.66f
        val lit = (f * REV_BARS).let { Math.round(it) }
        for (k in 0 until REV_BARS) {
            val h = size.height * (0.25f + 0.75f * Math.pow(k / (REV_BARS - 1.0), 1.5).toFloat())
            val c = when {
                k < lit -> C.Red.copy(alpha = 0.35f + 0.65f * (k + 1) / lit)
                k >= REV_RED -> C.Red.copy(alpha = 0.4f)
                else -> C.Track
            }
            drawRoundRect(c, androidx.compose.ui.geometry.Offset(k * step, size.height - h), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w * 0.4f))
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

enum class Banner { BLUETOOTH, PERMISSION, LOCATION, BT_SETTINGS }

@Composable
private fun StatusBanner(s: DashboardState, bt: BtStatus, onTap: (Banner) -> kotlin.Unit) {
    val (msg, kind) = when {
        bt.state == BtState.UNSUPPORTED -> "No Bluetooth adapter found" to Banner.BLUETOOTH
        bt.state == BtState.NO_PERMISSION -> "Bluetooth permission needed · tap to allow" to Banner.PERMISSION
        bt.state == BtState.OFF -> "Bluetooth is off · retrying (${bt.attempts}) · tap to enable" to Banner.BLUETOOTH
        bt.state == BtState.TURNING_ON -> "Bluetooth starting…" to Banner.BLUETOOTH
        s.engineLink == LinkState.NOT_PAIRED -> "OBD dongle not paired · pair \"OBDII\" in Bluetooth settings · tap" to Banner.BT_SETTINGS
        s.batteryLink == LinkState.NO_PERMISSION -> "Allow location permission (needed for Bluetooth scan) · tap" to Banner.PERMISSION
        s.batteryLink == LinkState.LOCATION_OFF -> "Location is off (needed to scan for the shunt) · tap to turn on" to Banner.LOCATION
        s.batteryLink == LinkState.WRONG_KEY -> "Shunt key mismatch · re-copy the key from VictronConnect" to Banner.BLUETOOTH
        s.batteryLink == LinkState.NO_SIGNAL -> "No signal from shunt · check instant readout is on" to Banner.BLUETOOTH
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().key(on = true, shape = RoundedCornerShape(scaledDp(12f)))
            .clickable { onTap(kind) }.padding(vertical = scaledDp(5f)),
        horizontalArrangement = Arrangement.Center,
    ) { Label(msg, size = 14f, color = C.OnRed) }
}

@Composable
private fun FuelMini(label: String, value: String, unit: String, modifier: Modifier) {
    Column(modifier.fit()) {
        Label(label, size = 11.5f)
        Num(value, 19.3f)
        Unit(unit, 10.9f)
    }
}

/** Fuel level as slanted segments that brighten towards the current level. */
@Composable
private fun FuelBar(frac: Float, color: Color, modifier: Modifier) {
    val f by androidx.compose.animation.core.animateFloatAsState(frac.coerceIn(0f, 1f), androidx.compose.animation.core.tween(300), label = "fuel")
    androidx.compose.foundation.Canvas(modifier) {
        val n = 20; val slant = size.height * 0.25f; val step = (size.width - slant) / n; val w = step * 0.74f
        val lit = Math.round(f * n)
        for (k in 0 until n) {
            val x = k * step
            val p = androidx.compose.ui.graphics.Path().apply { moveTo(x + slant, 0f); lineTo(x + slant + w, 0f); lineTo(x + w, size.height); lineTo(x, size.height); close() }
            drawPath(p, if (k < lit) color.copy(alpha = 0.45f + 0.55f * (k + 1) / lit) else C.Track)
        }
    }
}

/** Fuel range and the 2nd (house) battery side by side. Separate cards, so an alert colours only the reading it belongs to. */
@Composable
private fun FuelBatteryCard(e: EngineState?, b: BatteryState?, h: History, modifier: Modifier, graph: Boolean, onGraph: () -> kotlin.Unit, onTrips: () -> kotlin.Unit, onEcon: () -> kotlin.Unit, onClick: () -> kotlin.Unit) {
    val pct = e?.fuelLevelPct
    val fuelLevel = when { pct == null -> Level.Normal; pct < 10 -> Level.Alert; pct < 20 -> Level.Warn; else -> Level.Normal }
    val fuelAlert = fuelLevel == Level.Alert
    val soc = b?.socPct
    val battAlert = soc != null && soc < 20f
    val a = b?.currentA
    val dim = if (fuelAlert) C.Text else C.Dim
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
        Card(Modifier.weight(1f).fillMaxHeight().clickable { onClick() }, alert = fuelAlert, padding = 14f) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label(if (graph) "Fuel use, 2 min" else "Range", Modifier.weight(1f), size = 12.6f, color = dim)
                    Chip("Trips", height = 34f) { onTrips() }
                }
                // Tap the range or the bar for the fuel use graph; the rest of the card opens the fuel screen.
                Column(Modifier.weight(1f).fillMaxWidth().clickable { onGraph() }, verticalArrangement = Arrangement.SpaceEvenly) {
                    if (graph) {
                        Reading(U.cfg.dist(e?.rangeKm), U.cfg.distUnit, 22f, levelColor(fuelLevel))
                        Sparkline(h.l100, 0f, 30f, if (fuelAlert) C.Text else C.Red, Modifier.weight(1f).fillMaxWidth())
                    } else {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) { Reading(U.cfg.dist(e?.rangeKm), U.cfg.distUnit, 48f, levelColor(fuelLevel)) }
                        FuelBar((pct ?: 0) / 100f, if (fuelAlert) C.Text else if (fuelLevel == Level.Warn) C.Warn else C.Red, Modifier.fillMaxWidth().height(scaledDp(11f)))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = scaledDp(4f))) {
                        Label(e?.fuelLitres?.let { "${it.toInt()} L" } ?: NA, Modifier.weight(1f), size = 12.6f, color = C.Text)
                        Label(pct?.let { "$it%" } ?: "", size = 12.6f, color = dim)
                    }
                }
                // Tap to switch L/100km and km/L (same setting as Settings > Units); a flow has no per-distance form.
                val econ = U.cfg.econUnit.replace("L/100", "L/100 km")
                Row(Modifier.fillMaxWidth().clickable { onEcon() }, horizontalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
                    FuelMini("Now", U.cfg.econ(e?.instL100), econ, Modifier.weight(1f))
                    FuelMini("Average", U.cfg.econ(e?.avgL100), econ, Modifier.weight(1f))
                    FuelMini("Flow", e?.fuelRateLph?.let { f1(it) } ?: NA, "L/h", Modifier.weight(1f))
                }
            }
        }
        Card(Modifier.weight(1f).fillMaxHeight(), alert = battAlert, padding = 14f) {
            Column(Modifier.fillMaxSize()) {
                Label("2nd battery", size = 12.6f, color = if (battAlert) C.Text else C.Dim)
                val charging = a != null && a > 0.05f
                val tone = when { battAlert -> C.Text; soc != null && soc < 50f -> C.Warn; else -> C.Ok }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = scaledDp(3f)), contentAlignment = Alignment.Center) {
                    val d = minOf(maxWidth, maxHeight)
                    Box(Modifier.size(d), contentAlignment = Alignment.Center) {
                        Dial(soc?.div(100f), tone, Modifier.fillMaxSize(), stroke = 11f, centred = true, alert = battAlert)
                        Box(Modifier.width(d * 0.64f).height(d * 0.4f), contentAlignment = Alignment.Center) {
                            // The shunt reports no percentage until it has synchronised: show the voltage instead.
                            if (b != null && soc == null) Reading(f1(b.voltage), "V", 45f) else Reading(soc?.let { String.format(Locale.US, "%.0f", it) } ?: NA, "%", 45f)
                        }
                        val left = b?.timeToGoMin?.let { "${it / 60}h${"%02d".format(it % 60)} left" }
                        val line = when { b == null -> ""; soc == null -> "Not synced"; charging -> "Charging"; left != null -> left; a != null && a < -0.05f -> "In use"; else -> "Resting" }
                        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = d * 0.16f).width(d * 0.56f).height(d * 0.15f), contentAlignment = Alignment.Center) {
                            Label(line, Modifier.fit(), size = 12.6f, color = if (battAlert) C.Text else if (line == "Charging") C.Ok else C.Dim)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Reading(a?.let { (if (it >= 0) "+" else "−") + f1(kotlin.math.abs(it)) } ?: NA, "A", 21f, if (a != null && a >= 0 && !battAlert) C.Ok else C.Text)
                    Reading(b?.voltage?.let { f1(it) } ?: NA, "V", 21f)
                }
            }
        }
    }
}

/** A dial with its number; a tap swaps the dial for the last two minutes. */
@Composable
private fun GaugeCard(
    label: String, value: String, unit: String, frac: Float?, color: Color, zone: Float, level: Level, graph: Boolean, samples: List<Float>, min: Float, max: Float, modifier: Modifier, onTap: () -> kotlin.Unit,
) {
    val alert = level == Level.Alert
    val labelColor = if (alert) C.Text else C.Dim
    Card(modifier.clickable { onTap() }, alert = alert, padding = 14f) {
        if (graph) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(4f))) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(label, Modifier.weight(1f), size = 12.6f, color = labelColor)
                Reading(value, unit, 21f, levelColor(level))
            }
            Sparkline(samples, min, max, if (alert) C.Text else C.Red, Modifier.weight(1f).fillMaxWidth())
        } else Box(Modifier.fillMaxSize()) {
            Dial(frac, if (level == Level.Warn) C.Warn else color, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(scaledDp(108f)), zone = zone, ticks = true, knob = true, alert = alert)
            Box(Modifier.align(Alignment.TopStart).width(scaledDp(88f))) { Label(label, Modifier.fit(), size = 12.6f, color = labelColor) }
            Box(Modifier.align(Alignment.BottomStart).width(scaledDp(97f))) { Reading(value, unit, 32f, levelColor(level)) }
        }
    }
}

@Composable
private fun EngineColumn(e: EngineState?, h: History, modifier: Modifier, graphs: Set<Graph>, onGraph: (Graph) -> kotlin.Unit, media: @Composable (Modifier) -> kotlin.Unit = {}) {
    val gap = scaledDp(10f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        media(Modifier.weight(1.6f).fillMaxWidth())
        // Boost and coolant (the 5-speed manual has no gearbox temperature sender) side by side.
        val gb = e?.coolantC
        val level = when { gb == null -> Level.Normal; gb >= 108 -> Level.Alert; gb >= 102 -> Level.Warn; else -> Level.Normal }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            GaugeCard("Turbo boost", U.cfg.boost(e?.boostKpa), U.cfg.pressUnit, e?.boostKpa?.div(150f), C.Red, 0.8f, Level.Normal, Graph.BOOST in graphs, h.boost, 0f, 150f, Modifier.weight(1f).fillMaxHeight()) { onGraph(Graph.BOOST) }
            GaugeCard("Coolant", U.cfg.temp(gb), U.cfg.tempUnit, gb?.let { (it - 50) / 70f }, C.Text, 0.83f, level, Graph.COOLANT in graphs, h.coolant, 50f, 120f, Modifier.weight(1f).fillMaxHeight()) { onGraph(Graph.COOLANT) }
        }
        Card(Modifier.weight(0.8f).fillMaxWidth(), padding = 0f) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val cells = listOf(
                    Triple("Rail", U.cfg.rail(e?.fuelRailMpa), U.cfg.railUnit), Triple("ECU", e?.ecuVolts?.let { f1(it) } ?: NA, "V"),
                    Triple("Load", e?.loadPct?.toString() ?: NA, "%"), Triple("Intake", U.cfg.temp(e?.intakeC), U.cfg.tempUnit),
                )
                cells.forEachIndexed { i, (label, value, unit) ->
                    if (i > 0) Box(Modifier.width(scaledDp(1f)).fillMaxHeight(0.6f).background(C.Track))
                    Column(Modifier.weight(1f).padding(start = scaledDp(14f), end = scaledDp(6f)), verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                        Label(label, size = 12.6f)
                        Reading(value, unit, 28f)
                    }
                }
            }
        }
    }
}
