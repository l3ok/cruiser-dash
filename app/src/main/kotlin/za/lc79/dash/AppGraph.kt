package za.lc79.dash

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.LocationManager
import android.provider.Settings
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import za.lc79.dash.data.BluetoothGuard
import za.lc79.dash.data.DashboardState
import za.lc79.dash.data.DataRecorder
import za.lc79.dash.data.LinkState
import za.lc79.dash.data.ObdSource
import za.lc79.dash.data.VictronBleSource
import za.lc79.dash.settings.AppSettings
import za.lc79.dash.settings.DayNightDecider
import za.lc79.dash.settings.GearCapture
import za.lc79.dash.settings.GearTable
import za.lc79.dash.settings.SettingsStore
import za.lc79.dash.settings.Sun
import za.lc79.dash.ui.History
import za.lc79.dash.wifi.KeyValues
import za.lc79.dash.wifi.WifiConfigStore
import za.lc79.dash.wifi.WifiSupervisor

internal class PrefsKv(private val sp: SharedPreferences) : KeyValues {
    override fun get(key: String): String? = sp.getString(key, null)
    override fun put(key: String, value: String) { sp.edit().putString(key, value).apply() }
}

/**
 * Process-wide holder of every long-running source, started by [DashService] at boot, so Bluetooth, the OBD dongle,
 * the Victron shunt and Wi-Fi are connected, and the graphs and recorder are filling, whether or not the screen shows.
 */
class AppGraph(private val app: DashApp) {
    val appContext: android.content.Context get() = app
    /** An exception in any background coroutine is recorded, not fatal: it used to take the whole app down with it. */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            kotlinx.coroutines.CoroutineExceptionHandler { _, e -> za.lc79.dash.util.CrashLog.record("uncaught in a background coroutine", e) },
    )

    /** Runs a long-lived loop; if it ever throws, the failure is recorded and the loop starts again after 5 s. */
    private fun loop(name: String, block: suspend () -> Unit) = scope.launch {
        while (true) {
            try { block(); return@launch }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) {
                za.lc79.dash.util.CrashLog.record("background loop '$name' failed and was restarted", e)
                nav.log.add("! $name failed (${e.javaClass.simpleName}: ${e.message}); restarting")
                delay(5_000)
            }
        }
    }
    private fun kv(name: String) = PrefsKv(app.getSharedPreferences(name, Context.MODE_PRIVATE))

    val settings = SettingsStore(kv("settings"))
    val gearTable = GearTable(kv("gears"))
    val gearCapture = GearCapture(gearTable)
    val guard = BluetoothGuard(app)
    val speedCal = za.lc79.dash.settings.SpeedCal(kv("speedcal"))
    val obd = ObdSource(app, guard.status, gearTable, gearCapture, speedCal)
    val victronConfig = za.lc79.dash.settings.VictronConfigStore(kv("secrets"))
    private val victron = VictronBleSource(
        app, guard.status, { victronConfig.config.value.mac }, { victronConfig.config.value.key },
        obdLive = { obd.link.value == LinkState.LIVE },
        diag = { obd.log.setVictron(it) },
    )
    val wifi = WifiSupervisor(app, WifiConfigStore(kv("wifi")))
    val phone = za.lc79.dash.phone.PhoneBt(za.lc79.dash.phone.PhoneStore(kv("phone"))) {
        val c = wifi.store.config.value
        za.lc79.dash.phone.HotspotView(
            wanted = c.networks.isNotEmpty() && c.autoConnect,
            connected = wifi.ui.value.phase == za.lc79.dash.wifi.WifiPhase.CONNECTED, visible = wifi.visibleSsids,
        )
    }
    val eq = za.lc79.dash.audio.RadioEq(store = kv("equaliser"), log = { logEq(it) })
    val volume = za.lc79.dash.audio.RadioVolume(app, { settings.config.value.autoVolume }, { obd.engine.value?.speedKmh }, { phone.ui.value.inCall })
    val nav = za.lc79.dash.nav.NavHolder()
    private fun logEq(line: String) { nav.log.add(line) }
    val updater = za.lc79.dash.update.Updater(app, kv("update"), nav.log, BuildConfig.VERSION_CODE)
    val auth = za.lc79.dash.nav.DriveAuth(app, kv("drive"), nav.log)
    val planner = za.lc79.dash.nav.NavPlanner(
        kv("places"), nav.log, nav.info, za.lc79.dash.nav.GoogleDrive(auth, nav.log), locate = { lastFix() },
        launch = { launchMapsNavigation(it) }, toFront = { bringToFront() },
    )

    val media = za.lc79.dash.media.MediaCenter(
        app, scope, kv("media"), kv("tunein"), kv("spotify"),
        uploadReport = { report ->
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
            planner.uploadOnce("radio-probe", "cruiser-radio-probe-$stamp.txt", "text/plain", report.toByteArray())
        },
        uploadFile = { name, bytes -> planner.uploadOnce("tuner:$name", name, "application/octet-stream", bytes) },
    )

    val state: StateFlow<DashboardState> =
        combine(obd.engine, obd.link, victron.battery, victron.link) { e, el, b, bl ->
            DashboardState(engine = e, battery = b, engineLink = el, batteryLink = bl)
        }.stateIn(scope, SharingStarted.Eagerly, DashboardState())

    /** Graph history lives here (not in the screen), so it keeps filling while the dashboard is not showing. */
    val history = History()
    val recorder = DataRecorder(File(app.getExternalFilesDir(null) ?: app.filesDir, "rec"))

    private val filesBase = app.getExternalFilesDir(null) ?: app.filesDir
    val recUploader = za.lc79.dash.nav.RecordingUploader(
        listOf(
            za.lc79.dash.nav.RecordingUploader.Source(File(filesBase, "rec"), "rec-", "recordings"),
            za.lc79.dash.nav.RecordingUploader.Source(filesBase, "trip-", "trips"),
        ),
        planner, kv("places"),
    )

    private val _night = MutableStateFlow(false)
    val night: StateFlow<Boolean> = _night.asStateFlow()
    private val decider = DayNightDecider()
    private var lastSysBrightness = -1
    private var started = false
    private var autoTripStarted = false

    @Synchronized
    fun start() {
        if (started) return
        started = true
        // Refill the graphs from the last few minutes on disk (a restart should not leave a hole).
        try { history.restore(recorder.recent(System.currentTimeMillis() - 150_000)) } catch (_: Exception) {}
        evalDayNight()
        loop("bluetooth guard") { guard.run() }
        loop("victron") { victron.run() }
        loop("obd") { obd.run() }
        loop("link journal") {
            var last: LinkState? = null
            obd.link.collect { st -> if (st != last) { last = st; za.lc79.dash.util.StartupJournal.note(app, "OBD link: $st") } }
        }
        wifi.linkedSsid = {
            val on = phone.ui.value.connected?.mac?.let { za.lc79.dash.phone.macKey(it) }
            phone.store.config.value.phones.firstOrNull { za.lc79.dash.phone.macKey(it.mac) == on }?.ssid?.takeIf { it.isNotEmpty() }
        }
        wifi.start(scope)
        loop("phone bluetooth") { phone.run() }
        loop("volume") { volume.run() }
        loop("history") { historyAndRecorderLoop() }
        loop("day/night") { dayNightLoop() }
        loop("auto trip") { autoTripLoop() }
        loop("speed calibration") { speedCalLoop() }
        loop("places") { placesLoop() }
        loop("update check") { updateLoop() }
        media.start()
        loop("media sessions") { while (true) { media.tick(); delay(5_000) } }
    }

    /** The radio woke up / the screen came on / power was connected: skip back-off everywhere and reconnect now. */
    fun nudge(reason: String) {
        wifi.log.add("wake event: $reason")
        guard.refresh()
        if (reason == "ignition on" || reason == "woke from sleep") phone.wake(reason)
        obd.kick()
        wifi.connectNow("wake")
        wifi.scanNow(quiet = true)
    }

    // ------------------------------------------------------------------------------------ history + recorder
    private suspend fun historyAndRecorderLoop() {
        var tick = 0
        while (true) {
            val s = state.value
            history.push(s.engine, s.battery)
            if (tick++ % 2 == 0) recorder.append(s.engine, s.battery)
            delay(500)
        }
    }

    // ------------------------------------------------------------------------------------ navigation places
    private var rebindAttempts = 0
    private var lastToggle = 0L

    /**
     * "Notification access granted" does not mean Android has bound the listener (on this radio it often does not after a
     * reboot or update). Ask it to rebind; if that does not work, disable and re-enable the listener component, which makes
     * Android re-evaluate and bind it. [force] is the REBIND button: try everything now.
     */
    fun rebindNavListener(force: Boolean = false) {
        val granted = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(app).contains(app.packageName)
        if (nav.listener.value) { rebindAttempts = 0; return }
        if (!granted) return
        rebindAttempts++
        val cn = android.content.ComponentName(app, za.lc79.dash.nav.NavListener::class.java)
        if (rebindAttempts == 1 || force) diagnoseNavListener(cn)
        if (rebindAttempts <= 3 || force || rebindAttempts % 10 == 0) nav.log.add("asking Android to rebind the notification listener (attempt $rebindAttempts)")
        try { android.service.notification.NotificationListenerService.requestRebind(cn) }
        catch (e: Exception) { nav.log.add("! rebind failed: ${e.message}") }
        val now = android.os.SystemClock.elapsedRealtime()
        if ((force || rebindAttempts >= 3) && (force || now - lastToggle > 300_000L)) {
            lastToggle = now
            try {
                val pm = app.packageManager
                pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
                pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
                nav.log.add("toggled the listener component off and on to force Android to bind it")
            } catch (e: Exception) { nav.log.add("! component toggle failed: ${e.message}") }
        }
    }

    private fun diagnoseNavListener(cn: android.content.ComponentName) {
        try {
            val raw = Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners") ?: ""
            val entries = raw.split(":").filter { it.isNotBlank() }
            val ours = entries.filter { it.startsWith(app.packageName + "/") }
            val declared = app.packageManager.queryIntentServices(
                android.content.Intent("android.service.notification.NotificationListenerService").setPackage(app.packageName), 0,
            ).map { it.serviceInfo.name }
            nav.log.add("listener diag: ${entries.size} enabled listeners, ours=$ours, component state=${app.packageManager.getComponentEnabledSetting(cn)}, declared=$declared, android ${android.os.Build.VERSION.SDK_INT}")
        } catch (e: Exception) { nav.log.add("! listener diag failed: ${e.message}") }
    }

    /** Looks for a new release a minute after start and then every 6 hours (only reports; it never installs by itself). */
    private suspend fun updateLoop() {
        delay(60_000)
        while (true) {
            runCatching { updater.check(manual = false) }
            delay(6 * 3_600_000L)
        }
    }

    private suspend fun placesLoop() {
        auth.refresh()
        rebindNavListener()
        delay(20_000)
        var n = 0
        var recTick = 0
        while (true) {
            if (n++ % 15 == 0) {
                if (recTick++ % 20 == 0) runCatching { recUploader.run(force = false) }       // every 10 minutes
                rebindNavListener()
                // with the debug tools on, crash records and the start log go to the Drive uploads folder by themselves
                if (settings.config.value.debug) {
                    za.lc79.dash.util.CrashLog.text().takeIf { it.isNotBlank() }?.let {
                        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
                        runCatching { planner.uploadOnce("crash", "cruiser-crash-$stamp.txt", "text/plain", it.toByteArray()) }
                    }
                    za.lc79.dash.util.StartupJournal.text(app).takeIf { it.isNotBlank() }?.let {
                        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
                        runCatching { planner.uploadOnce("startup", "cruiser-startup-$stamp.txt", "text/plain", it.toByteArray()) }
                    }
                }
            }
            if (planner.syncDue()) runCatching { planner.sync() }
            planner.tick()
            delay(2_000)
        }
    }

    /** Newest position: live GPS/network updates while a destination is set, else the last known fix. */
    @SuppressLint("MissingPermission")
    private fun lastFix(): Pair<Double, Double>? {
        if (app.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        if (planner.ui.value.dest != null && !listening) {
            listening = true
            val l = object : android.location.LocationListener {
                override fun onLocationChanged(loc: android.location.Location) {}
                override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
                override fun onProviderEnabled(p: String) {}
                override fun onProviderDisabled(p: String) {}
            }
            listener = l
            for (pv in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER))
                runCatching { lm.requestLocationUpdates(pv, 3_000L, 0f, l, android.os.Looper.getMainLooper()) }
        } else if (planner.ui.value.dest == null && listening) {
            listening = false
            listener?.let { runCatching { lm.removeUpdates(it) } }
        }
        val now = System.currentTimeMillis()
        val loc = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.filter { now - it.time < 120_000 }.maxByOrNull { it.time } ?: return null
        return loc.latitude to loc.longitude
    }
    private var listening = false
    private var listener: android.location.LocationListener? = null

    fun launchMapsNavigation(p: za.lc79.dash.nav.Place): Boolean = try {
        val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("google.navigation:q=${p.lat},${p.lon}&mode=d"))
            .setPackage("com.google.android.apps.maps").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(i); true
    } catch (e: Exception) { nav.log.add("! Google Maps could not be started: ${e.message}"); false }

    /** Bring the dashboard in front of Google Maps (needs "Display over other apps", same as the boot pop-up). */
    fun bringToFront() {
        try {
            app.startActivity(android.content.Intent(app, MainActivity::class.java).addFlags(
                android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (e: Exception) { nav.log.add("! could not bring the dashboard to the front: ${e.message}") }
    }

    // ------------------------------------------------------------------------------------ GPS speed (tyre-size calibration)
    private var gpsListener: android.location.LocationListener? = null

    /** Listens to GPS (1 Hz) only while the engine runs and the mode is AUTO; fixes go to [speedCal] on the main looper. */
    @SuppressLint("MissingPermission")
    private suspend fun speedCalLoop() {
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        try {
            while (true) {
                val want = app.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                    speedCal.ui.value.mode == za.lc79.dash.settings.SpeedCalMode.AUTO && (state.value.engine?.rpm ?: 0) > 400
                if (want && gpsListener == null) {
                    val l = object : android.location.LocationListener {
                        override fun onLocationChanged(loc: android.location.Location) {
                            val now = android.os.SystemClock.elapsedRealtime()
                            val at = if (loc.elapsedRealtimeNanos > 0) loc.elapsedRealtimeNanos / 1_000_000 else now
                            speedCal.onGps(now, za.lc79.dash.settings.GpsFix(
                                atMs = at, speedMps = loc.speed, hasSpeed = loc.hasSpeed(),
                                speedAccMps = if (android.os.Build.VERSION.SDK_INT >= 26 && loc.hasSpeedAccuracy()) loc.speedAccuracyMetersPerSecond else null,
                                horizAccM = if (loc.hasAccuracy()) loc.accuracy else null, provider = loc.provider ?: "?",
                            ))
                        }
                        override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {}
                    }
                    gpsListener = l
                    runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, l, android.os.Looper.getMainLooper()) }
                } else if (!want && gpsListener != null) {
                    gpsListener?.let { runCatching { lm.removeUpdates(it) } }
                    gpsListener = null
                }
                delay(3_000)
            }
        } finally {
            gpsListener?.let { runCatching { lm.removeUpdates(it) } }
            gpsListener = null
        }
    }

    // ------------------------------------------------------------------------------------ auto trip recording
    fun setTripManual(on: Boolean) { autoTripStarted = false; obd.setTrip(on) }

    private suspend fun autoTripLoop() {
        var offSince = 0L
        obd.tripLogger.prune()
        while (true) {
            delay(2_000)
            val s = state.value
            val running = (s.engine?.rpm ?: 0) > 400
            val on = obd.trip.value.on
            if (settings.config.value.autoRecord) {
                if (running) offSince = 0L else if (offSince == 0L) offSince = System.currentTimeMillis()
                if (!on && running) { autoTripStarted = true; obd.setTrip(true) }
                else if (on && autoTripStarted && !running && offSince != 0L && System.currentTimeMillis() - offSince > 120_000) {
                    obd.setTrip(false); autoTripStarted = false; obd.tripLogger.prune()
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------ day / night + brightness
    /** Recomputes day/night now (also called when settings change) and applies system brightness if allowed. */
    fun evalDayNight() {
        val s = settings.config.value
        val elev = Sun.elevationDeg(s.lat, s.lon, System.currentTimeMillis())
        val n = decider.decide(s.themeMode, elev)
        _night.value = n
        applySystemBrightness(s.brightness(n))
    }

    private suspend fun dayNightLoop() {
        while (true) {
            updateLocation(settings.config.value)
            evalDayNight()
            delay(5_000)
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateLocation(s: AppSettings) {
        if (app.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val loc = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } ?: return
        if (abs(loc.latitude - s.lat) > 0.2 || abs(loc.longitude - s.lon) > 0.2) settings.update(s.copy(lat = loc.latitude, lon = loc.longitude))
    }

    private fun applySystemBrightness(fraction: Float) {
        if (!Settings.System.canWrite(app)) return
        val v = (fraction * 255).toInt().coerceIn(1, 255)
        if (v == lastSysBrightness) return
        lastSysBrightness = v
        runCatching {
            Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
        }
    }
}
