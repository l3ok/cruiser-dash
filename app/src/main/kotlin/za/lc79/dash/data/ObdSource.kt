package za.lc79.dash.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Finds the paired ELM327 ("OBDII"), keeps a session open to it and publishes live engine data.
 * Reconnects with backoff. Only runs while Bluetooth is ON.
 */
class ObdSource(
    private val app: Context,
    private val bt: StateFlow<BtStatus>,
    gearTable: za.lc79.dash.settings.GearTable? = null,
    gearCapture: za.lc79.dash.settings.GearCapture? = null,
    speedCal: za.lc79.dash.settings.SpeedCal? = null,
    private val transportFor: (BluetoothDevice) -> ElmTransport = { BtSppTransport(app, it) },
) {
    val log = ObdLog()
    val fuel = FuelTracker(PrefsStore(app.getSharedPreferences("fuel", Context.MODE_PRIVATE)), clock = { SystemClock.elapsedRealtime() })
    val meters = TripMeters(PrefsStore(app.getSharedPreferences("tripmeters", Context.MODE_PRIVATE)), clock = { SystemClock.elapsedRealtime() })
    private val acc = EngineAccumulator(clock = { SystemClock.elapsedRealtime() }, fuel = fuel, gearTable = gearTable, gearCapture = gearCapture, meters = meters, speedCal = speedCal)
    val tripLogger = TripLogger(app.getExternalFilesDir(null) ?: app.filesDir, clock = { SystemClock.elapsedRealtime() })
    val trip: StateFlow<TripStatus> get() = tripLogger.status
    private var tripWanted = false
    private val _engine = MutableStateFlow<EngineState?>(null)
    val engine: StateFlow<EngineState?> = _engine.asStateFlow()
    private val _link = MutableStateFlow(LinkState.OFF)
    val link: StateFlow<LinkState> = _link.asStateFlow()
    private val manual = Channel<String>(Channel.UNLIMITED)
    private val prefs = app.getSharedPreferences("obd", Context.MODE_PRIVATE)

    /** Start/stop trip logging (CSV on the head unit). Survives dongle reconnects. */
    fun setTrip(on: Boolean) {
        tripWanted = on
        if (on) { tripLogger.start("tank=${fuel.tankL}L k=${fuel.info.value.k}"); manual.trySend("!TRIP1") }
        else { manual.trySend("!TRIP0"); tripLogger.stop() }
    }

    @Volatile private var kicked = false

    /** Skip any reconnect back-off and try again now (screen on, power connected, Bluetooth just came up...). */
    fun kick() { kicked = true }

    private suspend fun pause(ms: Long) {
        var left = ms
        while (left > 0 && !kicked) { delay(minOf(250L, left)); left -= 250 }
        kicked = false
    }

    /** Raw command typed on the log screen; runs between polls. */
    fun sendRaw(cmd: String) { if (cmd.isNotBlank()) manual.trySend(cmd.trim()) }

    @SuppressLint("MissingPermission")
    private fun findDevice(): BluetoothDevice? {
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        val bonded = try { adapter.bondedDevices } catch (_: SecurityException) { return null }
        val saved = prefs.getString("mac", null)
        return bonded.firstOrNull { it.address == saved } ?: bonded.firstOrNull {
            val n = (it.name ?: "").uppercase()
            "OBD" in n || "ELM" in n || "V-LINK" in n || "VLINK" in n
        }
    }

    suspend fun run() {
        var fails = 0
        while (true) {
            if (bt.value.state != BtState.ON) {
                _link.value = LinkState.OFF; _engine.value = null; pause(1_000); continue
            }
            val dev = findDevice()
            if (dev == null) { _link.value = LinkState.NOT_PAIRED; _engine.value = null; pause(3_000); continue }

            _link.value = LinkState.CONNECTING
            val transport = transportFor(dev)
            val session = ObdSession(
                transport, log, acc, { SystemClock.elapsedRealtime() },
                onLink = { _link.value = it },
                onEngine = { _engine.value = it; tripLogger.snap(it, fuel.info.value) },
                trip = tripLogger,
            )
            try {
                log.add("connecting to ${dev.address}")
                transport.open()
                prefs.edit().putString("mac", dev.address).apply()
                fails = 0
                if (tripWanted) manual.trySend("!TRIP1")
                session.run(manual)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fails++
                log.add("! ${e.message}")
            } finally {
                transport.close()
            }
            _engine.value = null
            _link.value = if (fails >= 3) LinkState.NO_SIGNAL else LinkState.CONNECTING
            pause(minOf(2_000L * fails.coerceAtLeast(1), 15_000L))
        }
    }
}
