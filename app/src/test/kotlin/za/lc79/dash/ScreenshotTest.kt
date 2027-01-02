package za.lc79.dash

import androidx.compose.ui.test.swipeLeft
import androidx.compose.foundation.layout.fillMaxSize
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import java.io.File
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import za.lc79.dash.data.BtState
import za.lc79.dash.data.BtStatus
import za.lc79.dash.data.DashboardState
import za.lc79.dash.data.LinkState
import za.lc79.dash.data.SimulatedSource
import za.lc79.dash.ui.DashboardScreen
import za.lc79.dash.ui.History

/** Renders the dashboard to PNGs in $SHOT_DIR. Skipped when SHOT_DIR is unset. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val hist = History()

    private fun normal(): DashboardState {
        val sim = SimulatedSource()
        var s = sim.step(0.1)
        hist.clear()
        repeat(600) { i -> s = sim.step(0.1); if (i % 5 == 0) hist.push(s.engine, s.battery) }
        return s.copy(engineLink = LinkState.LIVE, batteryLink = LinkState.LIVE)
    }

    private fun shot(name: String, w: Int, h: Int, s: DashboardState, bt: BtStatus = BtStatus(BtState.ON), trip: za.lc79.dash.data.TripStatus = za.lc79.dash.data.TripStatus()) {
        val dir = System.getenv("SHOT_DIR") ?: return
        rule.mainClock.autoAdvance = false
        rule.setContent { DashboardScreen(s, bt, hist, trip = trip) }
        rule.mainClock.advanceTimeBy(1500)
        val v = rule.activity.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun normal1024() = shot("normal-1024x600", 1024, 600, normal())

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi", sdk = [34])
    fun normal1280() = shot("normal-1280x720", 1280, 720, normal())

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun stress1024() {
        val n = normal()
        shot(
            "alert-1024x600", 1024, 600,
            n.copy(
                engine = n.engine!!.copy(coolantC = 110, boostKpa = 128, fuelLevelPct = 8, fuelLitres = 10f, rangeKm = 74),
                battery = n.battery!!.copy(socPct = 17f, currentA = -14.2f, timeToGoMin = 75, voltage = 11.9f, consumedAh = -83f),
            ),
            BtStatus(BtState.OFF, 3),
        )
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun engineOff1024() {
        val n = normal()
        shot("engine-off-1024x600", 1024, 600, n.copy(engine = null, engineLink = LinkState.ENGINE_OFF))
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun log1024() {
        val dir = System.getenv("SHOT_DIR") ?: return
        val log = za.lc79.dash.data.ObdLog()
        log.setInfo("Adapter: ELM327 v1.5 | suffix: true | supported PIDs: 01 04 05 0B 0C 0D 0F 11 1C 1F 20 21 40")
        listOf("> ATZ", "< ELM327 v1.5", "> ATSP6", "< OK", "> 0100", "< SEARCHING... 41 00 98 3A 80 13", "> 010C1", "< 41 0C 1A F8", "> 010B1", "< 41 0B 8C", "! PID 23 not answering, pausing it for 5 min").forEach(log::add)
        log.addScan("HIT 21 05 -> 0A3B"); log.addScan("DIFF 21 05: 0A3B -> 1F40")
        log.setScanStatus("Scan 21 done: 7 hits. Run it again at different rpm to get a DIFF.")
        rule.mainClock.autoAdvance = false
        rule.setContent { za.lc79.dash.ui.LogScreen(log, normal().engine, {}, { null }, {}) }
        rule.mainClock.advanceTimeBy(500)
        val v = rule.activity.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1024, 600)
        val bmp = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(dir, "log-1024x600.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun fuelLab1024() {
        val dir = System.getenv("SHOT_DIR") ?: return
        val n = normal()
        val e = n.engine!!.copy(mafGps = 32.0f, pedalPct = 24)
        val fuel = za.lc79.dash.data.FuelInfo(0.0138, 96.0, 7.4, 88.0, 130.0, 8.4, "Calibrated: pump 41.2 L vs estimated 36.0 L over 280 km (actual 14.7 L/100). Model scaled x1.14.")
        rule.mainClock.autoAdvance = false
        rule.setContent { za.lc79.dash.ui.FuelScreen(e, fuel, za.lc79.dash.data.TripStatus(true, 1423, 372_000, "trip-20261125-071502.csv"), za.lc79.dash.ui.FuelActions()) {} }
        rule.mainClock.advanceTimeBy(500)
        val v = rule.activity.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1024, 600)
        val bmp = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(dir, "fuel-lab-1024x600.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun recording1024() {
        val n = normal()
        shot("recording-1024x600", 1024, 600, n, trip = za.lc79.dash.data.TripStatus(true, 1423, 372_000, "trip.csv"))
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun wifi1024() {
        val dir = System.getenv("SHOT_DIR") ?: return
        val log = za.lc79.dash.wifi.EventLog(clock = { 1_700_000_000_000L })
        listOf(
            "Wi-Fi supervisor started: UNISOC TS18, Android 11 (API 30), app targetSdk 28",
            "config: ssid='My iPhone' password=set auto-connect=true keep-awake=true probe=true",
            "CONNECTED to 'My iPhone' bssid=8a:4b:aa:12:34:56 signal=-52 dBm 2437 MHz link=72 Mbps",
            "signal -61 dBm",
            "supplicant: DISCONNECTED",
            "network LOST",
            "DROP #1 after 14m22s connected. Last signal=-61 dBm 2437 MHz link=65 Mbps internet(validated=true probe=true)",
            "scan: 14 networks, hotspot NOT visible",
            "connect (auto): enableNetwork(7)=true reconnect()=true",
            "scan: 15 networks, hotspot VISIBLE (-55 dBm 2437 MHz 8a:4b:aa:12:34:56)",
            "supplicant: ASSOCIATED",
            "CONNECTED to 'My iPhone' bssid=8a:4b:aa:12:34:56 signal=-54 dBm 2437 MHz link=72 Mbps (was down 47s)",
        ).forEach(log::add)
        val ui = za.lc79.dash.wifi.WifiUi(
            phase = za.lc79.dash.wifi.WifiPhase.CONNECTED, ssid = "My iPhone", rssi = -54, freqMhz = 2437, linkMbps = 72,
            ip = "172.20.10.4", internetOk = true, connectedSinceMs = android.os.SystemClock.elapsedRealtime() - 312_000, drops = 1,
            lastCause = "hotspot is NOT advertising: the phone's hotspot went to sleep or was turned off (open Personal Hotspot on the phone)",
        )
        rule.mainClock.autoAdvance = false
        val nearby = listOf(
            za.lc79.dash.wifi.NearbyNet("My iPhone", -48, 2462), za.lc79.dash.wifi.NearbyNet("HomeNet", -60, 5200),
            za.lc79.dash.wifi.NearbyNet("Workshop-2G", -72, 2437), za.lc79.dash.wifi.NearbyNet("Neighbour", -85, 2412),
        )
        rule.setContent { za.lc79.dash.ui.WifiScreen(ui, za.lc79.dash.wifi.WifiConfig(listOf(za.lc79.dash.wifi.WifiNet("My iPhone", "secret123"), za.lc79.dash.wifi.WifiNet("HomeNet", "x"))), log, za.lc79.dash.ui.WifiActions(), nearby, pickerOpen = true) {} }
        rule.mainClock.advanceTimeBy(500)
        val v = rule.activity.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1024, 600)
        val bmp = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(dir, "wifi-1024x600.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun renderContent(name: String, w: Int = 1024, h: Int = 600, content: @androidx.compose.runtime.Composable () -> Unit) {
        val dir = System.getenv("SHOT_DIR") ?: return
        rule.mainClock.autoAdvance = false
        rule.setContent(content)
        rule.mainClock.advanceTimeBy(500)
        val v = rule.activity.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun day1024() {
        za.lc79.dash.ui.C.day = true
        try { shot("day-1024x600", 1024, 600, normal()) } finally { za.lc79.dash.ui.C.day = false }
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi", sdk = [34])
    fun day1280() {
        za.lc79.dash.ui.C.day = true
        try { shot("day-1280x720", 1280, 720, normal()) } finally { za.lc79.dash.ui.C.day = false }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun settings1024() = settings("settings-1024x600")

    private fun settings(name: String) = renderContent(name) {
        za.lc79.dash.ui.SettingsScreen(za.lc79.dash.settings.AppSettings(), night = true, canWriteSettings = false, a = za.lc79.dash.ui.SettingsActions(), onFuelCal = {}, onGearCal = {}, onWifi = {}) {}
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun gear1024() {
        val e = normal().engine!!.copy(rpm = 1650, speedKmh = 43, gear = 3)
        renderContent("gear-1024x600") {
            za.lc79.dash.ui.GearScreen(e, za.lc79.dash.settings.GearTable.DEFAULT, za.lc79.dash.settings.GearCaptureState(3, true, 0.45f, "Hold a steady speed in gear 3, clutch fully out..."), za.lc79.dash.ui.GearActions()) {}
        }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun fuelCalibrating1024() {
        val e = normal().engine!!
        val tt = za.lc79.dash.data.TripSummary(1_700_000_000_000L, 18.4, 2.2)
        val fuel = za.lc79.dash.data.FuelInfo(
            0.0131, 118.0, 5.1, 38.0, 130.0, 13.4, "Calibration started. Drive normally (100 km or more is best), then fill to the brim again.",
            calibrating = true, thisTrip = tt, lastTrip = za.lc79.dash.data.TripSummary(1_699_990_000_000L, 24.0, 3.1), avg7dL100 = 13.1, tripCount = 7,
            history = listOf("2026-11-20  x1.14  41.2 L vs 36.0 L, 280 km"),
        )
        renderContent("fuel-calibration-1024x600") {
            za.lc79.dash.ui.FuelScreen(e, fuel, za.lc79.dash.data.TripStatus(), za.lc79.dash.ui.FuelActions()) {}
        }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun fuelStart1024() {
        val e = normal().engine!!
        val fuel = za.lc79.dash.data.FuelInfo(0.0125, 96.0, 0.0, 0.0, 130.0, null, "Not calibrated yet. Use FUEL CALIBRATION to start.")
        renderContent("fuel-start-1024x600") {
            za.lc79.dash.ui.FuelScreen(e, fuel, za.lc79.dash.data.TripStatus(), za.lc79.dash.ui.FuelActions()) {}
        }
    }

    private val demoTrips = listOf(
        za.lc79.dash.data.TripMeter(1_700_000_000_000L, 142.6, 18.9, 6_600_000, 7_200_000, 96),
        za.lc79.dash.data.TripMeter(1_699_900_000_000L, 1286.4, 171.0, 61_000_000, 66_000_000, 118),
    )

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun dashboardWithTrips1024() {
        val n = normal()
        renderContent("trips-dashboard-1024x600") { DashboardScreen(n, BtStatus(BtState.ON), hist, tripMeters = demoTrips) }
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi", sdk = [34])
    fun dashboardWithTrips1280() {
        val n = normal()
        renderContent("trips-dashboard-1280x720", 1280, 720) { DashboardScreen(n, BtStatus(BtState.ON), hist, tripMeters = demoTrips) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun tripScreen1024() = renderContent("trips-screen-1024x600") { za.lc79.dash.ui.TripScreen(demoTrips, za.lc79.dash.ui.TripActions()) {} }

    private fun arrowBitmap(): Bitmap {
        val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = android.graphics.Paint().apply { color = android.graphics.Color.WHITE; isAntiAlias = true; style = android.graphics.Paint.Style.FILL }
        val path = android.graphics.Path().apply { moveTo(48f, 6f); lineTo(88f, 46f); lineTo(60f, 46f); lineTo(60f, 90f); lineTo(36f, 90f); lineTo(36f, 46f); lineTo(8f, 46f); close() }
        c.drawPath(path, p)
        return b
    }

    private val demoNav get() = za.lc79.dash.nav.NavInfo(
        active = true, distance = "400 m", instruction = "Turn left onto Jan Smuts Ave", eta = "18:32", remaining = "12 min  ·  6.2 km", arrow = arrowBitmap(),
    )

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun navActive1024() {
        val n = normal()
        renderContent("nav-active-1024x600") { DashboardScreen(n, BtStatus(BtState.ON), hist, nav = demoNav, navAccess = true) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun navIdle1024() {
        val n = normal()
        renderContent("nav-idle-1024x600") { DashboardScreen(n, BtStatus(BtState.ON), hist, navAccess = false) }
    }

    @Test @Config(qualifiers = "w1280dp-h720dp-land-mdpi", sdk = [34])
    fun navActiveDay1280() {
        val n = normal()
        za.lc79.dash.ui.C.day = true
        try { renderContent("nav-active-day-1280x720", 1280, 720) { DashboardScreen(n, BtStatus(BtState.ON), hist, nav = demoNav, navAccess = true) } }
        finally { za.lc79.dash.ui.C.day = false }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun navScreen1024() {
        val log = za.lc79.dash.wifi.EventLog(clock = { 1_700_000_000_000L })
        listOf("maps: Turn left onto Jan Smuts Ave  |  400 m • 12 min (6.2 km) • ETA 18:32", "maps: Turn left onto Jan Smuts Ave  |  300 m • 12 min (6.2 km) • ETA 18:32").forEach(log::add)
        renderContent("nav-screen-1024x600") { za.lc79.dash.ui.NavScreen(demoNav, true, log, za.lc79.dash.ui.NavActions()) {} }
    }

    private val demoPlaces = za.lc79.dash.nav.PlacesUi(
        favourites = listOf(za.lc79.dash.nav.Place("Home", -26.1234, 28.0567), za.lc79.dash.nav.Place("Farm", -25.9, 28.1), za.lc79.dash.nav.Place("Engen Midrand", -25.99, 28.13), za.lc79.dash.nav.Place("Workshop", -26.2, 28.05)),
        favStatus = "4 places · synced 14:02",
        trips = listOf(
            za.lc79.dash.nav.PlaceList("Namibia 2027", listOf("Upington", "Ai-Ais", "Sesriem", "Swakopmund", "Etosha Okaukuejo").mapIndexed { i, n -> za.lc79.dash.nav.Place(n, -28.0 + i, 21.0 + i) }),
            za.lc79.dash.nav.PlaceList("Kruger 2027", listOf(za.lc79.dash.nav.Place("Satara", -24.4, 31.7))),
        ),
        tripName = "Namibia 2027", tripNext = 2, tripStatus = "2 trips · synced 14:02",
        dest = za.lc79.dash.nav.Dest(za.lc79.dash.nav.Place("Sesriem", -26.0, 23.0), za.lc79.dash.nav.Kind.TRIP, 2, 0),
    )

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun placesScreen1024() {
        renderContent("places-1024x600") { za.lc79.dash.ui.PlacesScreen(demoPlaces, za.lc79.dash.ui.PlacesActions(), {}, {}, {}, {}) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun arrivalPrompt1024() {
        val pr = za.lc79.dash.nav.ArrivalPrompt(za.lc79.dash.nav.Place("Ai-Ais", -27.0, 22.0), za.lc79.dash.nav.Kind.TRIP, za.lc79.dash.nav.Place("Sesriem", -26.0, 23.0), 2, 2, 5, "Namibia 2027")
        renderContent("arrival-1024x600") {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                za.lc79.dash.ui.PlacesScreen(demoPlaces, za.lc79.dash.ui.PlacesActions(), {}, {}, {}, {})
                za.lc79.dash.ui.ArrivalPrompt(pr, za.lc79.dash.ui.PlacesActions())
            }
        }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun faultCodes1024() {
        val st = za.lc79.dash.data.DtcState(
            at = 1L, mil = true, count = 2,
            stored = listOf(za.lc79.dash.data.Dtc("P0087", za.lc79.dash.data.Dtcs.describe("P0087")), za.lc79.dash.data.Dtc("P0299", za.lc79.dash.data.Dtcs.describe("P0299"))),
            pending = emptyList(), permanent = null,
        )
        renderContent("fault-codes-1024x600") { za.lc79.dash.ui.DtcScreen(st, za.lc79.dash.ui.DtcActions()) {} }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun checkEngine1024() {
        val s = normal()
        shot("check-engine-1024x600", 1024, 600, s.copy(engine = s.engine!!.copy(milOn = true, dtcCount = 2)))
    }

    private fun render(name: String, w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> kotlin.Unit) {
        val dir = System.getenv("SHOT_DIR") ?: return
        rule.mainClock.autoAdvance = false
        rule.setContent(content)
        rule.mainClock.advanceTimeBy(800)
        val v = rule.activity.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val playing = za.lc79.dash.media.NowPlaying(
        pkg = "com.spotify.music", appName = "Spotify", title = "Thunderstruck", artist = "AC/DC", album = "The Razors Edge", playing = true,
        positionMs = 62_000, durationMs = 292_000, stamp = android.os.SystemClock.elapsedRealtime(), src = za.lc79.dash.media.MediaSrc.SPOTIFY,
        queue = listOf("Thunderstruck", "Back In Black", "Highway to Hell"),
    )

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaStrip1024() {
        val n = normal()
        render("media-dashboard-1024x600", 1024, 600) { DashboardScreen(n, BtStatus(BtState.ON), hist, mediaNow = playing, mediaSelected = za.lc79.dash.media.MediaSrc.SPOTIFY) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaScreens1024() {
        val n = normal()
        render("media-now-1024x600", 1024, 600) { DashboardScreen(n, BtStatus(BtState.ON), hist, mediaNow = playing, mediaSelected = za.lc79.dash.media.MediaSrc.SPOTIFY, startScreen = 10) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaTuneIn1024() {
        val st = listOf(za.lc79.dash.media.Station("s6410", "Jacaranda FM", "The Drive with Rob & Roz"), za.lc79.dash.media.Station("s1", "947", "Joburg's own"), za.lc79.dash.media.Station("s2", "Kfm 94.5", "Cape Town"))
        val tune = za.lc79.dash.media.TuneInUi(query = "jac", results = st, favourites = st.take(1))
        val stream = za.lc79.dash.media.StreamUi(station = st[0], playing = true, track = "AC/DC - Thunderstruck")
        val now = playing.copy(pkg = "za.lc79.dash", appName = "Cruiser Dash", src = za.lc79.dash.media.MediaSrc.TUNEIN, title = "AC/DC - Thunderstruck", artist = "Jacaranda FM")
        render("media-tunein-1024x600", 1024, 600) { DashboardScreen(normal(), BtStatus(BtState.ON), hist, mediaNow = now, mediaSelected = za.lc79.dash.media.MediaSrc.TUNEIN, tuneUi = tune, streamUi = stream, startScreen = 10) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaSpotify1024() {
        val sp = za.lc79.dash.media.SpotifyUi(clientId = "", loggedIn = false, message = "Paste your Spotify Client ID first.")
        render("media-spotify-setup-1024x600", 1024, 600) { za.lc79.dash.ui.MediaScreen(playing, za.lc79.dash.media.MediaSrc.SPOTIFY, za.lc79.dash.media.TuneInUi(), za.lc79.dash.media.StreamUi(), sp, za.lc79.dash.media.RadioUi(), za.lc79.dash.ui.MediaActions()) {} }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaRadio1024() {
        val found = listOf(za.lc79.dash.media.TwStation(8870, "KFM 94.5"), za.lc79.dash.media.TwStation(9470, "947"), za.lc79.dash.media.TwStation(9990, "JACARANDA"), za.lc79.dash.media.TwStation(10230, "5FM"))
        val tw = za.lc79.dash.media.TwUi(available = true, status = "Tuner connected.", band = 0, freq = 9470, ps = "947", signal = 7, found = found, scanNote = "Scan done: 4 stations", msgs = 42)
        render("media-radio-1024x600", 1024, 600) { DashboardScreen(normal(), BtStatus(BtState.ON), hist, mediaSelected = za.lc79.dash.media.MediaSrc.RADIO, twUi = tw, startScreen = 10) }
    }

    private val fm = za.lc79.dash.media.TwUi(available = true, freq = 9470, ps = "947", signal = 7, audioOn = true,
        found = listOf(8870 to "KFM 94.5", 9470 to "947", 9990 to "JACARANDA", 10230 to "5FM", 10460 to "", 10530 to "SAfm").map { za.lc79.dash.media.TwStation(it.first, it.second) })

    private var tuned = 0
    private var eqOpened = 0
    private val gains = mutableListOf<Pair<Int, Int>>()
    private val tuneActions = za.lc79.dash.ui.MediaActions(onTwTune = { tuned = it }, eq = za.lc79.dash.ui.EqActions(onGain = { b, v -> gains += b to v }, onFactory = { eqOpened++ }))

    @androidx.compose.runtime.Composable
    private fun FmStrip() = DashboardScreen(normal(), BtStatus(BtState.ON), hist, navAccess = true, places = demoPlaces, mediaSelected = za.lc79.dash.media.MediaSrc.RADIO, twUi = fm, mediaActions = tuneActions)

    /** NOW PLAYING with the radio chosen and Spotify still listed, as it is after switching over from it. */
    @androidx.compose.runtime.Composable
    private fun FmNow(other: Boolean = false) = za.lc79.dash.ui.MediaScreen(playing.copy(playing = other), za.lc79.dash.media.MediaSrc.RADIO, za.lc79.dash.media.TuneInUi(), za.lc79.dash.media.StreamUi(),
        za.lc79.dash.media.SpotifyUi(), za.lc79.dash.media.RadioUi(), tuneActions, fm.copy(audioOn = !other), forceNow = true) {}

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaStations1024() = renderContent("media-stations-1024x600") { FmStrip() }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaNowFm1024() = renderContent("media-now-fm-1024x600") { FmNow() }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun stationsOnTheMainScreenScrollSideways() {
        rule.setContent { FmStrip() }
        fun left(t: String) = rule.onNode(hasText(t)).fetchSemanticsNode().positionInRoot.x
        val right = rule.onNode(androidx.compose.ui.test.hasTestTag("picks")).fetchSemanticsNode().boundsInRoot.right
        org.junit.Assert.assertTrue("more stations are off to the right", left("SAfm") > right)
        rule.mainClock.autoAdvance = false
        rule.onNode(androidx.compose.ui.test.hasTestTag("picks")).performTouchInput { swipeLeft() }
        rule.mainClock.advanceTimeBy(3_000)
        org.junit.Assert.assertTrue("scrolled into view", left("SAfm") < right)
        rule.onNode(hasText("SAfm")).performClick(); rule.mainClock.advanceTimeBy(200)
        org.junit.Assert.assertEquals(10530, tuned)
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun nowPlayingShowsTheRadio() {
        rule.setContent { FmNow() }
        org.junit.Assert.assertTrue(shown("FM1 · 94.7 MHz")); org.junit.Assert.assertTrue(shown("signal 7"))
        rule.onNode(hasText("JACARANDA")).performClick()
        rule.runOnIdle { org.junit.Assert.assertEquals(9990, tuned) }
    }

    private val eqReady = za.lc79.dash.audio.EqUi(za.lc79.dash.audio.EqUi.State.READY, 16, listOf(za.lc79.dash.audio.EqBand(11, 1, 2), za.lc79.dash.audio.EqBand(6, 1, 2), za.lc79.dash.audio.EqBand(9, 1, 1)), loud = 1, sub = 2, fader = 6)

    @androidx.compose.runtime.Composable
    private fun EqScreen(eq: za.lc79.dash.audio.EqUi) = za.lc79.dash.ui.MediaScreen(za.lc79.dash.media.NowPlaying(), za.lc79.dash.media.MediaSrc.RADIO, za.lc79.dash.media.TuneInUi(), za.lc79.dash.media.StreamUi(),
        za.lc79.dash.media.SpotifyUi(), za.lc79.dash.media.RadioUi(), tuneActions, fm, forceNow = true, eq = eq) {}

    private val eqWide = za.lc79.dash.audio.EqUi(za.lc79.dash.audio.EqUi.State.READY, 5, wide = za.lc79.dash.audio.Wide(za.lc79.dash.audio.Ak7604.PRESETS[4],
        mapOf(za.lc79.dash.audio.Knob.BASS to 7, za.lc79.dash.audio.Knob.BASS_HZ to 6, za.lc79.dash.audio.Knob.DELAY_FL to 1, za.lc79.dash.audio.Knob.DELAY_FR to 5, za.lc79.dash.audio.Knob.DELAY_RR to 3)))

    private fun eqShot(name: String, eq: za.lc79.dash.audio.EqUi = eqReady, page: String? = null) {
        val dir = System.getenv("SHOT_DIR") ?: return
        rule.setContent { EqScreen(eq) }
        rule.onNode(hasText("Equaliser")).performClick(); rule.waitForIdle()
        if (page != null) { rule.onNode(hasText(page)).performClick(); rule.waitForIdle() }
        val v = rule.activity.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1024, 600)
        val bmp = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliser1024() = eqShot("equaliser-1024x600")

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserDayLargeText1024() {
        val old = za.lc79.dash.ui.UiScale.text
        za.lc79.dash.ui.UiScale.text = 1.3f; za.lc79.dash.ui.C.day = true
        try { eqShot("equaliser-day-bigtext-1024x600") } finally { za.lc79.dash.ui.UiScale.text = old; za.lc79.dash.ui.C.day = false }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWide1024() = eqShot("equaliser-16-1024x600", eqWide)

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideBass1024() = eqShot("equaliser-16-bass-1024x600", eqWide, "Bass")

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideEffects1024() = eqShot("equaliser-16-effects-1024x600", eqWide, "Effects")

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideSpeakers1024() = eqShot("equaliser-16-speakers-1024x600", eqWide, "Speakers")

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideDelay1024() = eqShot("equaliser-16-delay-1024x600", eqWide, "Delay")

    private fun dayLarge(run: () -> Unit) {
        val old = za.lc79.dash.ui.UiScale.text
        za.lc79.dash.ui.UiScale.text = 1.3f; za.lc79.dash.ui.C.day = true
        try { run() } finally { za.lc79.dash.ui.UiScale.text = old; za.lc79.dash.ui.C.day = false }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideDayLargeText1024() = dayLarge { eqShot("equaliser-16-day-bigtext-1024x600", eqWide) }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideSpeakersDayLargeText1024() = dayLarge { eqShot("equaliser-16-speakers-day-bigtext-1024x600", eqWide, "Speakers") }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideDelayDayLargeText1024() = dayLarge { eqShot("equaliser-16-delay-day-bigtext-1024x600", eqWide, "Delay") }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideBassDayLargeText1024() = dayLarge { eqShot("equaliser-16-bass-day-bigtext-1024x600", eqWide, "Bass") }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideEffectsDayLargeText1024() = dayLarge { eqShot("equaliser-16-effects-day-bigtext-1024x600", eqWide, "Effects") }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserWideSliderFollowsTheFinger() {
        rule.setContent { EqScreen(eqWide.copy(wide = za.lc79.dash.audio.Wide())) }
        rule.onNode(hasText("Equaliser")).performClick()
        rule.onNode(androidx.compose.ui.test.hasTestTag("eq15")).performTouchInput { down(center); moveTo(bottomCenter); moveTo(topCenter); up() }
        rule.runOnIdle { org.junit.Assert.assertTrue(15 to 0 in gains); org.junit.Assert.assertEquals(15 to 24, gains.last()) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserSliderFollowsTheFinger() {
        rule.setContent { EqScreen(eqReady) }
        rule.onNode(hasText("Equaliser")).performClick()
        rule.onNode(androidx.compose.ui.test.hasTestTag("eq0")).performTouchInput { down(center); moveTo(topCenter); up() }
        rule.runOnIdle {
            org.junit.Assert.assertEquals("middle is flat", 0 to 7, gains.first()); org.junit.Assert.assertEquals("top is most", 0 to 14, gains.last())
        }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun equaliserOffersTheFactoryScreenForOtherChips() {
        rule.setContent { EqScreen(za.lc79.dash.audio.EqUi(za.lc79.dash.audio.EqUi.State.OTHER)) }
        rule.onNode(hasText("Equaliser")).performClick()
        rule.onNode(hasText("Open the radio's equaliser")).performClick()
        rule.runOnIdle { org.junit.Assert.assertEquals(1, eqOpened) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun noEqualiserButtonWithoutOne() {
        rule.setContent { za.lc79.dash.ui.MediaScreen(za.lc79.dash.media.NowPlaying(), za.lc79.dash.media.MediaSrc.RADIO, za.lc79.dash.media.TuneInUi(), za.lc79.dash.media.StreamUi(),
            za.lc79.dash.media.SpotifyUi(), za.lc79.dash.media.RadioUi(), za.lc79.dash.ui.MediaActions(), fm, forceNow = true) {} }
        org.junit.Assert.assertTrue(shown("Close")); org.junit.Assert.assertFalse(shown("Equaliser"))
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun nowPlayingShowsTheOtherPlayerWhenItPlays() {
        rule.mainClock.autoAdvance = false                        // the song position ticks for ever
        rule.setContent { FmNow(other = true) }
        rule.mainClock.advanceTimeBy(500)
        org.junit.Assert.assertFalse(shown("FM1 · 94.7 MHz"))
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaDayAndLargeText() {
        val n = normal()
        za.lc79.dash.ui.C.day = true
        try { render("media-day-1024x600", 1024, 600) { DashboardScreen(n, BtStatus(BtState.ON), hist, mediaNow = playing, mediaSelected = za.lc79.dash.media.MediaSrc.SPOTIFY) } } finally { za.lc79.dash.ui.C.day = false }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun mediaLargeText() {
        val n = normal()
        val old = za.lc79.dash.ui.UiScale.text
        za.lc79.dash.ui.UiScale.text = 1.3f
        try { render("media-bigtext-1024x600", 1024, 600) { DashboardScreen(n, BtStatus(BtState.ON), hist, mediaNow = playing, mediaSelected = za.lc79.dash.media.MediaSrc.SPOTIFY) } } finally { za.lc79.dash.ui.UiScale.text = old }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun spotifySongs1024() = renderContent("spotify-songs-1024x600") {
        val songs = (1..60).map { za.lc79.dash.media.SpItem("track", "spotify:track:$it", "Song number $it", "Artist $it") }
        za.lc79.dash.ui.MediaScreen(
            za.lc79.dash.media.NowPlaying(), za.lc79.dash.media.MediaSrc.SPOTIFY, za.lc79.dash.media.TuneInUi(), za.lc79.dash.media.StreamUi(),
            za.lc79.dash.media.SpotifyUi(loggedIn = true, user = "Demo", playlistName = "Road trip", playlistTracks = songs), za.lc79.dash.media.RadioUi(), za.lc79.dash.ui.MediaActions(),
        ) {}
    }

    private val favTune = za.lc79.dash.media.TuneInUi(favourites = listOf("Jacaranda FM", "947", "Kfm 94.5", "Radio Sonder Grense").mapIndexed { i, n -> za.lc79.dash.media.Station("s$i", n) })
    private val lists = za.lc79.dash.media.SpotifyUi(loggedIn = true, shuffleOn = true, playlists = listOf("Road trip", "Rock classics", "Kids").map { za.lc79.dash.media.SpItem("playlist", "spotify:playlist:$it", it) })

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun fullDashboardIdle1024() = renderContent("full-idle-1024x600") {
        DashboardScreen(normal(), BtStatus(BtState.ON), hist, navAccess = true, places = demoPlaces, tuneUi = favTune,
            phone = za.lc79.dash.phone.PhoneUi(true, "", za.lc79.dash.phone.PhoneLink.CONNECTED, batteryPct = 80), volume = za.lc79.dash.audio.VolumeUi(14), volumeOpen = true)
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun fullDashboardBusyLargeTextImperial1024() {
        val old = za.lc79.dash.ui.UiScale.text
        za.lc79.dash.ui.UiScale.text = 1.25f
        za.lc79.dash.ui.U.cfg = za.lc79.dash.settings.Units(za.lc79.dash.settings.DistUnit.MI, za.lc79.dash.settings.TempUnit.F, za.lc79.dash.settings.PressUnit.PSI, za.lc79.dash.settings.EconUnit.MPG)
        try {
            renderContent("full-busy-1024x600") {
                DashboardScreen(normal(), BtStatus(BtState.OFF, 3), hist, nav = demoNav, navAccess = true, places = demoPlaces, mediaNow = playing, mediaSelected = za.lc79.dash.media.MediaSrc.SPOTIFY, spotifyUi = lists)
            }
        } finally { za.lc79.dash.ui.UiScale.text = old; za.lc79.dash.ui.U.cfg = za.lc79.dash.settings.Units() }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun phones1024() {
        val a = za.lc79.dash.phone.Phone("AA:01", "My iPhone 11", "My iPhone"); val b = za.lc79.dash.phone.Phone("AA:02", "Work phone")
        val log = za.lc79.dash.wifi.EventLog(clock = { 1_700_000_000_000L })
        listOf("phone link: CONNECTED", "connected phone: My iPhone 11", "disconnect: hotspot 'My iPhone' is hidden: reconnecting My iPhone 11 so its automation turns it on (1 of 3)", "connect (auto): My iPhone 11").forEach(log::add)
        renderContent("phones-1024x600") {
            za.lc79.dash.ui.PhoneScreen(
                za.lc79.dash.phone.PhoneUi(true, "", za.lc79.dash.phone.PhoneLink.CONNECTED, a, false, listOf(a, b, za.lc79.dash.phone.Phone("AA:03", "Tablet"))),
                za.lc79.dash.phone.PhoneConfig(listOf(a, b)), listOf("My iPhone", "HomeNet"), log, za.lc79.dash.ui.PhoneActions(),
            ) {}
        }
    }

    @Test @Config(qualifiers = "w1024dp-h1500dp-land-mdpi", sdk = [34])
    fun settingsTall() = renderContent("settings-tall-1024x1500", 1024, 1500) {
        androidx.compose.foundation.layout.Box {
            za.lc79.dash.ui.SettingsScreen(za.lc79.dash.settings.AppSettings(), night = true, canWriteSettings = true, a = za.lc79.dash.ui.SettingsActions(), onFuelCal = {}, onGearCal = {}, onWifi = {}) {}
        }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun volumeCornerOpensOnTapAndHidesAfterThreeQuietSeconds() {
        val steps = ArrayList<Boolean>()
        rule.mainClock.autoAdvance = false
        val n = normal()
        rule.setContent { DashboardScreen(n, BtStatus(BtState.ON), hist, volume = za.lc79.dash.audio.VolumeUi(14), onVolume = { steps += it }) }
        rule.mainClock.advanceTimeBy(500)
        fun shown() = rule.onAllNodes(hasText("Volume")).fetchSemanticsNodes().isNotEmpty()
        org.junit.Assert.assertFalse(shown())
        rule.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width - 40f, height - 40f)) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500); org.junit.Assert.assertTrue(shown())
        rule.mainClock.advanceTimeBy(2_000)
        rule.onAllNodes(hasText("+"))[0].performTouchInput { click() }
        rule.mainClock.advanceTimeBy(2_000); org.junit.Assert.assertTrue("a tap restarts the 3 seconds", shown())
        rule.mainClock.advanceTimeBy(1_500); org.junit.Assert.assertFalse(shown())
        org.junit.Assert.assertEquals(listOf(true), steps)
    }

    private val batt76 = za.lc79.dash.phone.PhoneUi(true, "", za.lc79.dash.phone.PhoneLink.CONNECTED, batteryPct = 76)

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun lookNight1024() = renderContent("look-night-1024x600") {
        DashboardScreen(normal(), BtStatus(BtState.ON), hist, nav = demoNav, navAccess = true, places = demoPlaces, mediaNow = playing, mediaSelected = za.lc79.dash.media.MediaSrc.SPOTIFY, spotifyUi = lists, phone = batt76)
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun lookDay1024() {
        za.lc79.dash.ui.C.day = true
        try { renderContent("look-day-1024x600") {
            DashboardScreen(normal(), BtStatus(BtState.ON), hist, nav = demoNav, navAccess = true, places = demoPlaces, mediaNow = playing, mediaSelected = za.lc79.dash.media.MediaSrc.SPOTIFY, spotifyUi = lists, phone = batt76)
        } } finally { za.lc79.dash.ui.C.day = false }
    }

    /** Everything that can appear in the top bar at once, and all graphs open. */
    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun lookCrowdedTopBarAndGraphs1024() = renderContent("look-crowded-1024x600") {
        val n = normal()
        DashboardScreen(
            n.copy(engine = n.engine!!.copy(speedKmh = 128, milOn = true, dtcCount = 2, coolantC = 104, fuelLevelPct = 16), battery = n.battery!!.copy(socPct = 41f, currentA = -6.3f, timeToGoMin = 320), engineLink = LinkState.SIM, batteryLink = LinkState.LIVE),
            BtStatus(BtState.ON), hist, nav = demoNav, navAccess = true, places = demoPlaces, phone = batt76,
            trip = za.lc79.dash.data.TripStatus(true, 1423, 3_725_000, "trip.csv"), update = za.lc79.dash.update.UpdateUi(available = true), graphsOpen = za.lc79.dash.ui.Graph.values().toSet(),
        )
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun settingsDay1024() {
        za.lc79.dash.ui.C.day = true
        try { settings("settings-day-1024x600") } finally { za.lc79.dash.ui.C.day = false }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun placesDay1024() {
        za.lc79.dash.ui.C.day = true
        try { renderContent("places-day-1024x600") { za.lc79.dash.ui.PlacesScreen(demoPlaces, za.lc79.dash.ui.PlacesActions(), {}, {}, {}, {}) } } finally { za.lc79.dash.ui.C.day = false }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun lookNoData1024() = renderContent("look-nodata-1024x600") {
        val n = normal()
        DashboardScreen(n.copy(engine = null, engineLink = LinkState.CONNECTING, battery = n.battery!!.copy(socPct = null)), BtStatus(BtState.ON), za.lc79.dash.ui.History(), navAccess = false)
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun tapTurnsRangeIntoGraphAndBack() {
        val n = normal(); val s = n.copy(engine = n.engine!!.copy(fuelLitres = 96.5f))
        rule.setContent { DashboardScreen(s, BtStatus(BtState.ON), hist) }
        fun graph() = rule.onAllNodes(hasText("Fuel use, 2 min")).fetchSemanticsNodes().isNotEmpty()
        org.junit.Assert.assertEquals(false, graph())
        rule.onNode(hasText("96 L")).performClick(); rule.waitForIdle()
        org.junit.Assert.assertEquals(true, graph())
        rule.onNode(hasText("96 L")).performClick(); rule.waitForIdle()
        org.junit.Assert.assertEquals(false, graph())
    }

    private fun exportItems() = za.lc79.dash.media.sortForExport(
        listOf(
            za.lc79.dash.media.ExportItem("com.spotify.music", "Spotify", "com.spotify.music  v9.2", emptyList(), 84_000_000, false, za.lc79.dash.media.ExportGroup.APP),
            za.lc79.dash.media.ExportItem("com.sprd.engineermode", "EngineerMode", "com.sprd.engineermode  v2.0", emptyList(), 6_400_000, true, za.lc79.dash.media.ExportGroup.APP),
            za.lc79.dash.media.ExportItem("com.tw.core", "TWCore", "com.tw.core  v7.3", emptyList(), 900_000, true, za.lc79.dash.media.ExportGroup.APP),
            za.lc79.dash.media.ExportItem("/system/framework/services.jar", "services.jar", "/system/framework", emptyList(), 12_000_000, false, za.lc79.dash.media.ExportGroup.FILE),
        ),
    )

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun exportScreenSendsOnlyWhatIsTicked() {
        var sent: Pair<Set<String>, Boolean>? = null
        rule.setContent { za.lc79.dash.ui.ExportScreen(za.lc79.dash.media.ExportUi(exportItems()), za.lc79.dash.ui.ExportActions(onExport = { ids, r -> sent = ids to r })) {} }
        fun tap(text: String) = rule.onNode(hasText(text, substring = true)).performClick()
        tap("Export selected"); rule.runOnIdle { org.junit.Assert.assertEquals(emptySet<String>() to true, sent) }
        tap("EngineerMode"); tap("Export selected")
        rule.runOnIdle { org.junit.Assert.assertEquals(setOf("com.sprd.engineermode") to true, sent) }
        rule.onNode(hasText("System files")).performClick(); tap("services.jar"); tap("Boot / system report"); tap("Export selected (2")
        rule.runOnIdle { org.junit.Assert.assertEquals(setOf("com.sprd.engineermode", "/system/framework/services.jar") to false, sent) }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun exportScreen1024() = renderContent("export-1024x600") { za.lc79.dash.ui.ExportScreen(za.lc79.dash.media.ExportUi(exportItems()), za.lc79.dash.ui.ExportActions()) {} }

    private fun settings(state: androidx.compose.runtime.MutableState<za.lc79.dash.settings.AppSettings>) = rule.setContent {
        za.lc79.dash.ui.SettingsScreen(state.value, night = true, canWriteSettings = true, a = za.lc79.dash.ui.SettingsActions(onEdit = { f -> state.value = f(state.value) }), onFuelCal = {}, onGearCal = {}, onWifi = {}) {}
    }

    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test @Config(qualifiers = "w1024dp-h3000dp-port-mdpi", sdk = [34])   // tall enough to need no scrolling
    fun fiveTapsOnTheVersionShowTheDebugTools() {
        val st = androidx.compose.runtime.mutableStateOf(za.lc79.dash.settings.AppSettings())
        settings(st)
        fun tapVersion(n: Int) = repeat(n) { rule.onNode(hasText("no warranty", substring = true)).performClick(); rule.mainClock.advanceTimeBy(200) }
        fun debug() = rule.runOnIdle { st.value.debug }
        for (t in listOf("Debug", "Hide debug", "GitHub repo", "Token")) org.junit.Assert.assertFalse(t, rule.onAllNodes(hasText(t)).fetchSemanticsNodes().isNotEmpty())
        rule.mainClock.autoAdvance = false
        tapVersion(4); org.junit.Assert.assertFalse(debug())
        rule.mainClock.advanceTimeBy(2_500)                       // a pause starts the count again
        tapVersion(4); org.junit.Assert.assertFalse(debug())
        tapVersion(1); org.junit.Assert.assertTrue(debug())
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
        for (t in listOf("▸ Debug", "GitHub repo", "Token")) org.junit.Assert.assertTrue(t, shown(t))
        rule.onNode(hasText("Hide debug")).performClick()
        org.junit.Assert.assertFalse(debug()); org.junit.Assert.assertFalse(shown("GitHub repo"))
    }

    private fun dash(debug: Boolean) {
        val log = za.lc79.dash.wifi.EventLog(clock = { 0L })
        rule.setContent {
            DashboardScreen(normal(), BtStatus(BtState.ON), hist, log = za.lc79.dash.data.ObdLog(), wifiLog = log, phoneLog = log, navLog = log, settings = za.lc79.dash.settings.AppSettings(debug = debug))
        }
    }

    private fun tap(text: String) { rule.onAllNodes(hasText(text))[0].performClick(); rule.waitForIdle() }
    private fun holdLogo() { rule.onNode(androidx.compose.ui.test.hasContentDescription("Toyota Land Cruiser")).performTouchInput { longClick() }; rule.waitForIdle() }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun logsAreHiddenWithoutDebug() {
        dash(false)
        holdLogo(); org.junit.Assert.assertTrue("a long press is just a tap: settings", shown("Text size")); tap("Close")
        tap("OBD"); org.junit.Assert.assertTrue("fault codes", shown("Clear codes")); tap("Close")
        tap("Shunt"); org.junit.Assert.assertTrue("settings", shown("Text size")); tap("Close")
        tap("Wi-Fi"); org.junit.Assert.assertTrue(shown("Connect now")); org.junit.Assert.assertFalse(shown("Export")); tap("Close")
        tap("Destinations"); org.junit.Assert.assertTrue(shown("Folders")); org.junit.Assert.assertFalse(rule.onAllNodes(hasText("Log")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun logsOpenWithDebug() {
        dash(true)
        holdLogo(); org.junit.Assert.assertTrue(shown("Scan 21")); tap("Close")
        tap("OBD"); org.junit.Assert.assertTrue(shown("Scan 21")); tap("Close")
        tap("Wi-Fi"); org.junit.Assert.assertTrue(shown("Export")); tap("Close")
        tap("Destinations"); tap("Log"); org.junit.Assert.assertTrue(shown("Google Maps navigation"))
    }

    @Test @Config(qualifiers = "w1024dp-h2700dp-land-mdpi", sdk = [34])
    fun settingsDebugTall() {
        val st = androidx.compose.runtime.mutableStateOf(za.lc79.dash.settings.AppSettings(debug = true))
        renderContent("settings-debug-1024x2700", 1024, 2700) {
            za.lc79.dash.ui.SettingsScreen(st.value, night = true, canWriteSettings = true, a = za.lc79.dash.ui.SettingsActions(), onFuelCal = {}, onGearCal = {}, onWifi = {}) {}
        }
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun cameraReplacesTheSettingsButton() {
        var opened = 0
        rule.setContent { DashboardScreen(normal(), BtStatus(BtState.ON), hist, onCamera = { opened++ }) }
        val d = { t: String -> androidx.compose.ui.test.hasContentDescription(t) }
        org.junit.Assert.assertEquals(0, rule.onAllNodes(d("Settings")).fetchSemanticsNodes().size)
        rule.onNode(d("Rear camera")).performClick(); rule.runOnIdle { org.junit.Assert.assertEquals(1, opened) }
        rule.onNode(d("Toyota Land Cruiser")).performTouchInput { click() }; rule.waitForIdle()
        org.junit.Assert.assertTrue(shown("Text size"))
    }

    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [34])
    fun camera1024() = renderContent("camera-1024x600") {
        DashboardScreen(normal(), BtStatus(BtState.ON), hist, nav = demoNav, navAccess = true, places = demoPlaces, mediaNow = playing, mediaSelected = za.lc79.dash.media.MediaSrc.SPOTIFY, spotifyUi = lists, phone = batt76,
            update = za.lc79.dash.update.UpdateUi(available = true), onCamera = {})
    }
}
