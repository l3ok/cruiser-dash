package za.lc79.dash.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BtState { UNSUPPORTED, NO_PERMISSION, OFF, TURNING_ON, ON }

data class BtStatus(val state: BtState = BtState.ON, val attempts: Int = 0)

/**
 * Head units can bring Bluetooth up late (or not at all) after boot. This watches the
 * adapter, keeps trying to switch it on while it is off (backing off 5s -> 30s), and
 * publishes the state so the UI can show it. The real OBD/Victron sources should wait
 * for [BtState.ON] and (re)connect whenever it flips to ON.
 *
 * Note: Android 13+ blocks apps from enabling Bluetooth silently; there enable() only
 * works if the head unit's firmware lets the app do it, otherwise the user taps the banner.
 */
class BluetoothGuard(private val app: Context) {
    private val _status = MutableStateFlow(BtStatus(BtState.OFF))
    val status: StateFlow<BtStatus> = _status.asStateFlow()
    private var attempts = 0

    private val adapter: BluetoothAdapter?
        get() = app.getSystemService(BluetoothManager::class.java)?.adapter

    private fun hasConnectPermission() =
        Build.VERSION.SDK_INT < 31 ||
            app.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun refresh() {
        val a = adapter
        val st = when {
            a == null -> BtState.UNSUPPORTED
            !hasConnectPermission() -> BtState.NO_PERMISSION
            a.state == BluetoothAdapter.STATE_ON -> BtState.ON
            a.state == BluetoothAdapter.STATE_TURNING_ON -> BtState.TURNING_ON
            else -> BtState.OFF
        }
        _status.value = BtStatus(st, attempts)
    }

    @SuppressLint("MissingPermission")
    fun tryEnable(): Boolean = try {
        @Suppress("DEPRECATION")
        adapter?.enable() ?: false
    } catch (e: SecurityException) {
        false
    }

    /** Runs until cancelled; launch it in a STARTED-scoped coroutine. */
    suspend fun run() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) = refresh()
        }
        app.registerReceiver(receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        try {
            var wait = 5_000L
            while (true) {
                refresh()
                if (_status.value.state == BtState.OFF) {
                    attempts++
                    tryEnable()
                    refresh()
                    wait = (wait * 2).coerceAtMost(30_000L)
                } else {
                    wait = 5_000L
                }
                delay(wait)
            }
        } finally {
            app.unregisterReceiver(receiver)
        }
    }
}
