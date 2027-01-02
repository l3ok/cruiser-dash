package za.lc79.dash

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import za.lc79.dash.data.BtState
import za.lc79.dash.ui.Banner
import za.lc79.dash.ui.DashboardScreen
import za.lc79.dash.ui.C
import za.lc79.dash.ui.FuelActions
import za.lc79.dash.ui.GearActions
import androidx.compose.foundation.layout.fillMaxSize
import za.lc79.dash.ui.ArrivalPrompt
import za.lc79.dash.ui.DiagActions
import za.lc79.dash.ui.DtcActions
import za.lc79.dash.ui.DriveActions
import za.lc79.dash.ui.NavActions
import za.lc79.dash.ui.PlacesActions
import za.lc79.dash.ui.SettingsActions
import za.lc79.dash.ui.TripActions
import za.lc79.dash.ui.UiScale
import za.lc79.dash.ui.UpdateActions
import za.lc79.dash.ui.WifiActions

class MainActivity : ComponentActivity() {
    private val vm: DashboardViewModel by viewModels()
    private val guard get() = vm.guard

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { guard.refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        za.lc79.dash.util.StartupJournal.note(this, "dashboard opened (service running=${DashService.running})")
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        hideSystemBars()
        // Head-unit launchers bring the bar back when we return from Home; hide it again whenever it reappears.
        @Suppress("DEPRECATION")
        window.decorView.setOnSystemUiVisibilityChangeListener { vis ->
            if (vis and View.SYSTEM_UI_FLAG_FULLSCREEN == 0) window.decorView.postDelayed({ hideSystemBars() }, 1_500)
        }
        requestBtPermissions()
        // Keep everything running when this screen is not showing (and start it at boot via BootReceiver).
        androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, DashService::class.java))

        setContent {
            val state = vm.state.collectAsStateWithLifecycle().value
            val bt = guard.status.collectAsStateWithLifecycle().value
            val fuel = vm.fuelInfo.collectAsStateWithLifecycle().value
            val trip = vm.trip.collectAsStateWithLifecycle().value
            val wifi = vm.wifi.ui.collectAsStateWithLifecycle().value
            val wifiCfg = vm.wifi.store.config.collectAsStateWithLifecycle().value
            val eqUi = vm.eq.ui.collectAsStateWithLifecycle().value
            val volumeUi = vm.volume.ui.collectAsStateWithLifecycle().value
            val phoneUi = vm.phone.ui.collectAsStateWithLifecycle().value
            val phoneCfg = vm.phone.store.config.collectAsStateWithLifecycle().value
            val nearby = vm.wifi.nearby.collectAsStateWithLifecycle().value
            val settings = vm.settings.config.collectAsStateWithLifecycle().value
            val night = vm.night.collectAsStateWithLifecycle().value
            val ratios = vm.gearRatios.collectAsStateWithLifecycle().value
            val meters = vm.tripMeters.collectAsStateWithLifecycle().value
            val navInfo = vm.nav.info.collectAsStateWithLifecycle().value
            val navListening = vm.nav.listener.collectAsStateWithLifecycle().value
            val places = vm.places.collectAsStateWithLifecycle().value
            val victron = vm.victronConfig.collectAsStateWithLifecycle().value
            val modulesUi = vm.obdLog.modules.collectAsStateWithLifecycle().value
            val dtcUi = vm.obdLog.dtc.collectAsStateWithLifecycle().value
            val crashUi = vm.crash.collectAsStateWithLifecycle().value
            val updateUi = vm.update.collectAsStateWithLifecycle().value
            val speedCalUi = vm.speedCal.collectAsStateWithLifecycle().value
            val authUi = vm.auth.ui.collectAsStateWithLifecycle().value
            val cap = vm.gearCapture.collectAsStateWithLifecycle().value
            val mediaNow = vm.media.hub.now.collectAsStateWithLifecycle().value
            val mediaSel = vm.media.selected.collectAsStateWithLifecycle().value
            val tuneUi = vm.media.tunein.collectAsStateWithLifecycle().value
            val streamUi = vm.media.stream.ui.collectAsStateWithLifecycle().value
            val spUi = vm.media.sp.collectAsStateWithLifecycle().value
            val radioUi = vm.media.radio.collectAsStateWithLifecycle().value
            val exportUi = vm.media.export.collectAsStateWithLifecycle().value
            val mc = vm.media
            val twUi = mc.tw.ui.collectAsStateWithLifecycle().value
            val mediaActions = za.lc79.dash.ui.MediaActions(
                onPlayPause = {
                    // our own TuneIn player answers directly; everything else goes through its media session
                    if (mediaNow.src == za.lc79.dash.media.MediaSrc.TUNEIN && mediaNow.pkg == packageName) { if (streamUi.playing) mc.stream.pause() else mc.stream.resume() }
                    else if (!mediaNow.active && mediaSel == za.lc79.dash.media.MediaSrc.TUNEIN) mc.switchTo(za.lc79.dash.media.MediaSrc.TUNEIN)
                    else mc.hub.playPause()
                },
                onNext = mc.hub::next, onPrev = mc.hub::prev, onSeek = mc.hub::seek, onQueueItem = mc.hub::playQueueItem,
                onSwitch = mc::switchTo, onAllowAccess = ::openNavAccessSettings,
                eq = if (hasEqualiser) eqActions else null,
                onOpenRadio = { mc.openRadioApp() }, onProbe = mc::probe,
                onTwShown = mc::radioShown, onTwSeek = mc.tw::seek, onTwStep = mc.tw::step, onTwBand = mc.tw::setBand, onTwTune = mc.tw::tune,
                onTwPreset = mc.tw::preset, onTwScan = mc.tw::scan, onTwStopScan = mc.tw::stopScan, onTwAuto = mc.tw::autoStore, onTwOff = mc.tw::off, onTwResume = mc.tw::resume, onOpenUrl = ::openInBrowser, onReportOnly = mc::exportReportOnly,
                onTuneSearch = mc::tuneSearch, onPlayStation = mc::playStation, onToggleFav = mc::toggleFavourite, onStopStream = mc.stream::stop, onTuneClear = mc::tuneClearResults,
                onSpClient = mc::spSetClient, onSpLoginUrl = mc::spLoginUrl, onSpRedirect = mc::spOnRedirect,
                onSpLogout = mc::spLogout, onSpSearch = mc::spSearch, onSpPlaylists = mc::spPlaylists,
                onSpPlay = mc::spPlay, onSpDevices = mc::spDevices, onSpChoose = mc::spChooseDevice,
                onSpShuffle = mc::spShuffleToggle, onSpPlaylistTrack = mc::spPlayPlaylistTrack, onSpRadio = mc::spRadio,
            )
            // Theme, text size and brightness follow the settings and the sun.
            C.day = !night
            UiScale.text = settings.textScale
            za.lc79.dash.ui.U.cfg = settings.units
            androidx.compose.runtime.LaunchedEffect(night, settings.dayBrightnessPct, settings.nightBrightnessPct) {
                window.attributes = window.attributes.also { it.screenBrightness = settings.brightness(night) }
            }
            val pa = PlacesActions(
                onGoFavourite = vm.planner::goFavourite, onGoTrip = vm.planner::goTrip, onNextStop = vm.planner::goNext,
                onSync = vm::syncPlaces, onSelectTrip = vm.planner::selectTrip,
                onRestart = vm.planner::restartTrip, onCancelRoute = vm.planner::cancelDest,
                onPromptRoute = vm.planner::promptRoute, onPromptSkip = vm.planner::promptSkip, onPromptDismiss = vm.planner::dismissPrompt,
            )
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            DashboardScreen(
                state, bt, history = vm.history, onBanner = ::onBanner,
                log = vm.obdLog, onSendRaw = vm::sendRaw, onExportLog = vm::exportLog,
                fuel = fuel, trip = trip,
                wifi = wifi, wifiCfg = wifiCfg, wifiLog = vm.wifi.log, wifiNearby = nearby,
                wifiActions = WifiActions(
                    onSave = vm.wifi.store::update, onConnect = { vm.wifi.connectNow("manual") }, onScan = { vm.wifi.refreshNearby() },
                    onExport = vm::exportWifi, onOverlay = ::openOverlaySettings, onOpenPicker = { vm.wifi.refreshNearby() },
                ),
                fuelActions = FuelActions(
                    onTrip = vm::setTrip, onFull = vm::fuelFull, onSetLevel = vm::fuelLevel, onExportTrip = vm::exportTrip,
                    onStartCal = vm::startFuelCal, onCancelCal = vm::cancelFuelCal, onFinishCal = vm::finishFuelCal,
                    onNudge = vm::nudgeFuel, onResetModel = vm::resetFuelModel, onResetAverage = vm::resetFuelAverage,
                ),
                settings = settings, night = night, canWriteSettings = canWrite.value,
                settingsActions = SettingsActions(onEdit = vm::editSettings, onAllowBrightness = ::openWriteSettings),
                tripMeters = meters, tripActions = TripActions(onReset = vm::resetTrip),
                nav = navInfo, navAccess = navAccess.value, navListening = navListening, navLog = vm.nav.log,
                navActions = NavActions(onOpenMaps = ::openMaps, onAllow = ::openNavAccessSettings, onExport = vm::exportNav, onRebind = vm::rebindNav),
                gearRatios = ratios, gearCapture = cap,
                gearActions = GearActions(
                    onCapture = vm::startGearCapture, onCancel = vm::cancelGearCapture,
                    onCount = vm::setGearCount, onReset = vm::resetGears,
                ),
                places = places, placesActions = pa, auth = authUi,
                dtc = dtcUi, modules = modulesUi,
                dtcActions = DtcActions(onRead = { vm.sendRaw("!DTC") }, onClear = { vm.sendRaw("!CLEARDTC") }, onScanModules = { vm.sendRaw("!MODULES") }, onStopScan = { vm.sendRaw("!STOP") }),
                crash = crashUi, diag = DiagActions(onExport = vm::exportCrashes, onClear = vm::clearCrashes, onExportStartup = vm::exportStartup),
                speedCal = speedCalUi,
                mediaNow = mediaNow, mediaSelected = mediaSel, tuneUi = tuneUi, streamUi = streamUi, spotifyUi = spUi, radioUi = radioUi, mediaActions = mediaActions, twUi = twUi, eqUi = eqUi,
                onOpenDevOptions = ::openDeveloperOptions,
                onCamera = if (hasCamera) ::openCamera else null,
                volume = volumeUi, onVolume = vm.volume::step, onVolumeShown = vm.volume::refresh,
                phone = phoneUi, phoneCfg = phoneCfg, phoneLog = vm.phone.log,
                exportUi = exportUi, exportActions = za.lc79.dash.ui.ExportActions(onLoad = mc::loadExportList, onExport = mc::exportSelected, onStop = mc::stopExport),
                phoneActions = za.lc79.dash.ui.PhoneActions(onSave = vm.phone.store::update, onConnect = vm.phone::connectNow, onDisconnect = vm.phone::disconnectNow, onRefresh = vm.phone::refresh, onExport = vm::exportPhones),
                speedCalActions = za.lc79.dash.ui.SpeedCalActions(onMode = vm::setSpeedCalMode, onNudge = vm::nudgeSpeedCal, onFreeze = vm::freezeSpeedCal, onReset = vm::resetSpeedCal),
                update = updateUi, updateActions = UpdateActions(onCheck = vm::checkUpdate, onDownload = vm::downloadUpdate, onInstall = ::installUpdate), victron = victron, onSaveVictron = vm::saveVictron,
                driveActions = DriveActions(
                    onSave = { f, t, l -> vm.planner.setFolders(f, t, l); vm.syncPlaces() }, onToggleUpload = vm.planner::setUploadLogs, onToggleRecordings = vm.planner::setUploadRecordings, onUploadRecordingsNow = vm::uploadRecordingsNow, onSignIn = ::signInDrive,
                    onCycle = ::chooseGoogleAccount, onSync = vm::syncPlaces,
                ),
            )
            ArrivalPrompt(places.prompt, pa)
            }
        }
    }

    /** Opens the system installer on the downloaded APK (Android first asks once to allow installs from this app). */
    private fun installUpdate() {
        val u = vm.updater
        if (!u.canInstall()) {
            u.note("Allow 'Install unknown apps' for this app, come back, and tap Install again.")
            try { startActivity(u.unknownSourcesIntent()) } catch (_: Exception) { u.note("This radio has no 'Install unknown apps' screen.") }
            return
        }
        val i = u.installIntent()
        if (i == null) { u.note("Nothing downloaded yet."); return }
        try { startActivity(i) } catch (e: Exception) { u.note("Could not open the installer: ${e.message}") }
    }

    private val chooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == RESULT_OK && vm.auth.onChosen(r.data)) vm.auth.signIn(this) { vm.syncPlaces() }
            else if (r.resultCode != RESULT_OK) vm.auth.note("Account choice cancelled.")
        }

    private fun chooseGoogleAccount() {
        vm.auth.note("Opening the Google account chooser…")
        try { chooserLauncher.launch(vm.auth.chooserIntent()) }
        catch (e: Exception) { vm.auth.note("This radio cannot show the account chooser: ${e.message}") }
    }

    /** SIGN IN: pick the Google account if none is chosen yet, then Google's one-time "allow read-only Drive" screen. */
    private fun signInDrive() {
        if (vm.auth.account() == null) chooseGoogleAccount()
        else vm.auth.signIn(this) { vm.syncPlaces() }
    }

    private val canWrite = androidx.compose.runtime.mutableStateOf(false)
    private val navAccess = androidx.compose.runtime.mutableStateOf(false)

    private fun openNavAccessSettings() {
        try { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        catch (_: Exception) { vm.nav.log.add("! this head unit has no 'Notification access' settings screen") }
    }

    /** Spotify login in the radio's own browser (if it has one); Spotify then redirects to cruiserdash://callback, handled in [onNewIntent]. */
    private fun openInBrowser(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }
        catch (e: Exception) { android.widget.Toast.makeText(this, "This radio has no web browser.", android.widget.Toast.LENGTH_LONG).show() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.toString()?.takeIf { it.startsWith(za.lc79.dash.media.SpotifyAuth.REDIRECT) }?.let { vm.media.spOnRedirect(it) }
    }

    private fun openMaps() {
        val i = packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
        if (i == null) vm.nav.log.add("! Google Maps is not installed on this radio") else startActivity(i)
    }

    private fun openWriteSettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            vm.wifi.log.add("! this head unit has no 'Modify system settings' screen")
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            vm.wifi.log.add("! this head unit has no 'Display over other apps' screen")
        }
    }

    /** Opens Android's Developer Options screen directly, bypassing the car's own password-locked settings screen. */
    private fun openDeveloperOptions() {
        try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) {
            try { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e2: Exception) { vm.wifi.log.add("! could not open Developer Options or Settings: ${e.message}") }
        }
    }

    private val hasCamera by lazy { RearCamera.state(this) != RearCamera.State.ABSENT }

    private fun openCamera() {
        val problem = RearCamera.open(this) ?: return
        vm.nav.log.add("! rear camera: $problem")
        android.widget.Toast.makeText(this, problem, android.widget.Toast.LENGTH_LONG).show()
    }

    private val hasEqualiser by lazy { Equaliser.present(this) }

    private val eqActions by lazy {
        val eq = vm.eq
        za.lc79.dash.ui.EqActions(
            onShown = eq::refresh, onPreset = eq::preset, onFlat = eq::flat, onGain = eq::gain, onFreq = eq::freq,
            onLoud = eq::loud, onSub = eq::sub, onFader = eq::fader, onBalance = eq::balance, onFactory = ::openEqualiser,
            onTurn = eq::turn,
        )
    }

    private fun openEqualiser() {
        val problem = Equaliser.open(this) ?: return
        vm.nav.log.add("! equaliser: $problem")
        android.widget.Toast.makeText(this, problem, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // Older vendor SystemUI builds only honour the legacy flags.
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    override fun onPause() { AutoStart.hidden(); super.onPause() }

    override fun onResume() {
        super.onResume()
        AutoStart.shown(this)
        RearCamera.hideClose()
        vm.auth.refresh()
        vm.rebindNavSoft()
        canWrite.value = android.provider.Settings.System.canWrite(this)
        navAccess.value = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        hideSystemBars()
        window.decorView.postDelayed({ hideSystemBars() }, 400)   // some launchers show the bar just after resume
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun requestBtPermissions() {
        val wanted = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
    }

    private fun onBanner(kind: Banner) {
        when (kind) {
            Banner.PERMISSION -> requestBtPermissions()
            Banner.BT_SETTINGS -> try {
                startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
            } catch (_: Exception) {}
            Banner.LOCATION -> try {
                startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            } catch (_: Exception) {}
            Banner.BLUETOOTH ->
                if (guard.status.value.state == BtState.NO_PERMISSION) {
                    requestBtPermissions()
                } else if (!guard.tryEnable()) {
                    try { startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } catch (_: Exception) {}
                }
        }
    }
}
