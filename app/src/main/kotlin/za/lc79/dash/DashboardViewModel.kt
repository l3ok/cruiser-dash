package za.lc79.dash

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import za.lc79.dash.data.DashboardState
import za.lc79.dash.data.FuelInfo
import za.lc79.dash.data.TripStatus

class DashboardViewModel(private val app: Application) : AndroidViewModel(app) {
    private val graph get() = (app as DashApp).graph
    init { graph.start() }

    val guard get() = graph.guard
    private val obd get() = graph.obd
    val obdLog get() = obd.log
    val fuelInfo: StateFlow<FuelInfo> get() = obd.fuel.info
    val trip: StateFlow<TripStatus> get() = obd.trip
    val state: StateFlow<DashboardState> get() = graph.state
    val wifi get() = graph.wifi
    val phone get() = graph.phone
    val volume get() = graph.volume
    val eq get() = graph.eq
    fun exportPhones(): String? {
        val name = "cruiser-phones-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"
        return saveToDownloads(name, "text/plain", phone.exportText().toByteArray())
    }
    val tripMeters get() = obd.meters.state
    val nav get() = graph.nav
    val planner get() = graph.planner
    fun rebindNav() = graph.rebindNavListener(force = true)
    fun rebindNavSoft() = graph.rebindNavListener()
    val places get() = graph.planner.ui
    val auth get() = graph.auth
    val crash get() = za.lc79.dash.util.CrashLog.state
    fun uploadRecordingsNow() { graph.scope.launch { val m = graph.recUploader.run(force = true).ifEmpty { "Sign in to Google Drive first (Settings > Google Drive)." }; toast(m) } }
    fun clearCrashes() = za.lc79.dash.util.CrashLog.clear()
    fun exportCrashes(): String? {
        val name = "cruiser-crash-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"
        return saveToDownloads(name, "text/plain", za.lc79.dash.util.CrashLog.text().ifEmpty { "No crashes recorded.\n" }.toByteArray())
    }
    fun exportStartup(): String? {
        val name = "cruiser-startup-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"
        val ctx = graph.appContext
        val head = "service running=${za.lc79.dash.DashService.running}\n"
        return saveToDownloads(name, "text/plain", (head + za.lc79.dash.util.StartupJournal.text(ctx).ifEmpty { "Journal is empty.\n" }).toByteArray())
    }
    val updater get() = graph.updater
    val update get() = graph.updater.ui
    fun checkUpdate(repo: String, token: String) { graph.updater.setConfig(repo, token); graph.scope.launch { graph.updater.check() } }
    fun downloadUpdate() { graph.scope.launch { graph.updater.download() } }
    val victronConfig get() = graph.victronConfig.config
    fun saveVictron(mac: String, key: String): String? = graph.victronConfig.save(mac, key)
    fun syncPlaces() { graph.scope.launch { runCatching { graph.planner.sync() } } }
    fun exportNav(): String? {
        val name = "cruiser-nav-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"
        return saveToDownloads(name, "text/plain", nav.log.exportText().toByteArray())
    }
    fun resetTrip(i: Int) = obd.meters.reset(i)
    val settings get() = graph.settings
    val night get() = graph.night
    val history get() = graph.history
    val gearRatios get() = graph.gearTable.ratios
    val gearCapture get() = graph.gearCapture.state
    val speedCal get() = graph.speedCal.ui
    val media get() = graph.media
    fun setSpeedCalMode(m: za.lc79.dash.settings.SpeedCalMode) = graph.speedCal.setMode(m)
    fun nudgeSpeedCal(d: Double) = graph.speedCal.nudgeManual(d)
    fun freezeSpeedCal() = graph.speedCal.freezeAuto()
    fun resetSpeedCal() = graph.speedCal.resetLearning()

    fun editSettings(f: (za.lc79.dash.settings.AppSettings) -> za.lc79.dash.settings.AppSettings) { settings.edit(f); graph.evalDayNight() }
    fun startGearCapture(g: Int) = graph.gearCapture.start(g, android.os.SystemClock.elapsedRealtime())
    fun cancelGearCapture() = graph.gearCapture.cancel()
    fun setGearCount(n: Int) = graph.gearTable.setCount(n)
    fun resetGears() = graph.gearTable.reset()
    fun startFuelCal() = obd.fuel.startCalibration()
    fun cancelFuelCal() = obd.fuel.cancelCalibration()
    fun finishFuelCal(l: Double): String = obd.fuel.finishCalibration(l)
    fun nudgeFuel(f: Double) = obd.fuel.nudge(f)
    fun resetFuelModel() = obd.fuel.resetModel()
    fun resetFuelAverage(): String = obd.fuel.resetAverage()

    fun sendRaw(cmd: String) = obd.sendRaw(cmd)
    fun setTrip(on: Boolean) = graph.setTripManual(on)
    fun fuelFull() = obd.fuel.setFull()
    fun fuelLevel(l: Double) = obd.fuel.setLevel(l)

    /** Copies the newest trip CSV to Downloads. Returns the file name, or null. */
    fun exportTrip(): String? {
        val f = obd.tripLogger.latestFile() ?: return null
        return saveToDownloads(f.name, "text/csv", f.readBytes())
    }

    fun exportWifi(): String? {
        val name = "cruiser-wifi-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"
        return saveToDownloads(name, "text/plain", wifi.exportText().toByteArray())
    }

    /** Writes the OBD log to Downloads (no permission needed on Android 10+). Returns the file name. */
    fun exportLog(): String? {
        val name = "cruiser-obd-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".txt"
        return saveToDownloads(name, "text/plain", obd.log.exportText().toByteArray())
    }

    /** Saves to Downloads and, when switched on in Settings, also uploads to the configured Drive folder in the background. */
    private fun saveToDownloads(name: String, mime: String, bytes: ByteArray): String? {
        val saved = saveLocal(name, mime, bytes)
        if (graph.planner.canUpload()) graph.scope.launch { toast(graph.planner.uploadLog(name, mime, bytes)) }
        return saved
    }

    private fun toast(msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(app, msg, android.widget.Toast.LENGTH_LONG).show() }
    }

    private fun saveLocal(name: String, mime: String, bytes: ByteArray): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return null
            app.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            name
        } catch (_: Exception) { null }
    }
}
