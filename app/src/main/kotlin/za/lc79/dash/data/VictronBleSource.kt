package za.lc79.dash.data

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Listens to the SmartShunt's Instant Readout broadcasts (no pairing, no connection).
 * Only runs while Bluetooth is ON; (re)starts scanning whenever that flips back on.
 *
 * Scans unfiltered and filters in software: hardware manufacturer-data filters are unreliable on
 * some head-unit Bluetooth chips. [diag] reports what the scan is seeing, for the log screen.
 */
class VictronBleSource(
    private val app: Context,
    private val bt: StateFlow<BtStatus>,
    private val macProvider: () -> String,
    private val keyProvider: () -> String,
    private val obdLive: () -> Boolean = { false },
    private val diag: (String) -> Unit = {},
) {
    // MAC and key are typed in Settings and can change while running.
    private val mac get() = macProvider()
    private var keyFor = ""
    private var keyCached: ByteArray? = null
    private val key: ByteArray? get() {
        val h = keyProvider()
        if (h != keyFor) { keyFor = h; keyCached = VictronDecoder.parseKey(h) }
        return keyCached
    }
    private var cfgSig = ""
    private val _battery = MutableStateFlow<BatteryState?>(null)
    val battery: StateFlow<BatteryState?> = _battery.asStateFlow()
    private val _link = MutableStateFlow(LinkState.OFF)
    val link: StateFlow<LinkState> = _link.asStateFlow()

    @Volatile private var lastOk = 0L
    @Volatile private var lastBadKey = 0L
    private var scanning = false
    private var scanStartedAt = 0L
    private var scanMode = ScanSettings.SCAN_MODE_LOW_LATENCY
    private var startErr = ""

    // diagnostics
    @Volatile private var results = 0
    @Volatile private var victronAdverts = 0
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile private var nOk = 0
    @Volatile private var nWrongKey = 0
    @Volatile private var nInsane = 0
    @Volatile private var nOtherType = 0
    @Volatile private var nMalformed = 0
    @Volatile private var lastHex = ""
    @Volatile private var lastMalformed = ""

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::handle)
        override fun onScanFailed(errorCode: Int) { scanning = false; startErr = "scan failed, code $errorCode" }
    }

    private fun handle(r: ScanResult) {
        results++
        val data = r.scanRecord?.getManufacturerSpecificData(VictronDecoder.COMPANY_ID) ?: return
        victronAdverts++
        val addr = r.device.address.uppercase()
        seen.merge(addr, 1, Int::plus)
        val k = key ?: return
        val mine = addr == mac.uppercase()
        // The configured address is authoritative; otherwise accept a Victron advert whose key-check byte matches.
        val keyByteMatches = data.size > 7 && data[0] == 0x10.toByte() && data[7] == k[0]
        if (!mine && !keyByteMatches) return
        if (mine) lastHex = data.joinToString("") { "%02X".format(it) }
        when (val d = VictronDecoder.decode(data, k)) {
            is VictronDecoder.Result.Ok -> {
                nOk++
                _battery.value = d.battery
                lastOk = SystemClock.elapsedRealtime()
            }
            VictronDecoder.Result.WrongKey -> { nWrongKey++; lastBadKey = SystemClock.elapsedRealtime() }
            VictronDecoder.Result.Insane -> { nInsane++; lastBadKey = SystemClock.elapsedRealtime() }
            VictronDecoder.Result.NotBatteryMonitor -> nOtherType++
            is VictronDecoder.Result.Malformed -> { nMalformed++; lastMalformed = d.why }
        }
    }

    private fun hasScanPermission() = if (Build.VERSION.SDK_INT >= 31) {
        app.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
    } else {
        app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun locationOn(): Boolean {
        if (Build.VERSION.SDK_INT > 30) return true      // not needed for BLE scan on 12+ (neverForLocation)
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
        return LocationManagerCompat.isLocationEnabled(lm)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!scanning) return
        scanning = false
        try {
            app.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: Exception) {}
    }

    @SuppressLint("MissingPermission")
    private fun startScan(): Boolean = try {
        val scanner = app.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            startErr = "no BLE scanner (BLE unsupported or adapter not ready)"; false
        } else {
            scanMode = if (obdLive()) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_LATENCY
            scanner.startScan(null, ScanSettings.Builder().setScanMode(scanMode).build(), callback)
            scanning = true
            scanStartedAt = SystemClock.elapsedRealtime()
            startErr = ""
            true
        }
    } catch (e: SecurityException) {
        startErr = "permission: ${e.message}"
        _link.value = LinkState.NO_PERMISSION
        false
    } catch (e: Exception) {
        startErr = "${e.javaClass.simpleName}: ${e.message}"
        false
    }

    private fun report(now: Long) {
        val devices = seen.entries.sortedByDescending { it.value }.take(6).joinToString(" ") { "${it.key}x${it.value}" }
        val age = if (lastOk == 0L) "never" else "${(now - lastOk) / 1000}s ago"
        diag(
            "Victron: link=${_link.value} scanning=$scanning mode=${if (scanMode == ScanSettings.SCAN_MODE_BALANCED) "balanced" else "low-latency"} " +
                "bt=${bt.value.state} perm=${hasScanPermission()} location=${locationOn()} err='$startErr' | " +
                "scan results=$results victronAdverts=$victronAdverts decoded ok=$nOk wrongKey=$nWrongKey insane=$nInsane " +
                "otherType=$nOtherType malformed=$nMalformed(${lastMalformed.ifEmpty { "-" }}) lastOk=$age | want mac=${mac.uppercase()} | " +
                "victron devices seen: ${devices.ifEmpty { "none" }} | last advert: ${lastHex.ifEmpty { "-" }} | decrypted fields: ${VictronDecoder.lastRaw.ifEmpty { "-" }}",
        )
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        val sig = mac + "|" + keyProvider()
        if (sig != cfgSig) {      // settings changed: forget the old shunt's data and start counting afresh
            cfgSig = sig; lastOk = 0L; lastBadKey = 0L; _battery.value = null
            nOk = 0; nWrongKey = 0; nInsane = 0; nOtherType = 0; nMalformed = 0; lastHex = ""; lastMalformed = ""
            stopScan()
        }
        if (key == null || mac.isBlank()) { _link.value = LinkState.OFF; startErr = "no MAC/key configured"; report(now); return }
        if (bt.value.state != BtState.ON) { stopScan(); _battery.value = null; _link.value = LinkState.OFF; report(now); return }
        if (!hasScanPermission()) { stopScan(); _link.value = LinkState.NO_PERMISSION; report(now); return }
        if (!locationOn()) { stopScan(); _battery.value = null; _link.value = LinkState.LOCATION_OFF; report(now); return }

        // Restart a silent scan occasionally (>=30s apart, well within Android's start throttling).
        val wantMode = if (obdLive()) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_LATENCY
        if (scanning && (now - maxOf(lastOk, scanStartedAt) > 30_000 || (wantMode != scanMode && now - scanStartedAt > 30_000))) stopScan()
        if (!scanning && now - scanStartedAt >= 3_000) startScan()      // never restart faster than every 3 s
        if (!scanning && scanStartedAt != 0L && startErr.isNotEmpty() && _link.value != LinkState.NO_PERMISSION) _link.value = LinkState.NO_SIGNAL

        val fresh = lastOk != 0L && now - lastOk < 10_000
        if (!fresh) _battery.value = null
        if (scanning || fresh) _link.value = when {
            fresh -> LinkState.LIVE
            lastBadKey != 0L && now - lastBadKey < 10_000 -> LinkState.WRONG_KEY
            lastOk == 0L && now - scanStartedAt < 15_000 -> LinkState.SCANNING
            else -> LinkState.NO_SIGNAL
        }
        report(now)
    }

    suspend fun run() {
        try {
            while (true) {
                tick()
                delay(1_000)
            }
        } finally {
            stopScan()
        }
    }
}
