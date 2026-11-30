package za.lc79.dash.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.SystemClock
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Classic-Bluetooth SPP link to an ELM327 clone. Reads never block: they poll available() against a deadline. */
@SuppressLint("MissingPermission")
class BtSppTransport(private val app: Context, private val device: BluetoothDevice) : ElmTransport {
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override suspend fun open() = withContext(Dispatchers.IO) {
        try { app.getSystemService(BluetoothManager::class.java)?.adapter?.cancelDiscovery() } catch (_: Exception) {}
        val uuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        // Clones are picky: try secure, insecure, then the reflection channel-1 hack.
        val makers = listOf<() -> BluetoothSocket>(
            { device.createRfcommSocketToServiceRecord(uuid) },
            { device.createInsecureRfcommSocketToServiceRecord(uuid) },
            { device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(device, 1) as BluetoothSocket },
        )
        var last: Exception? = null
        for (make in makers) {
            var s: BluetoothSocket? = null
            try {
                s = make()
                s.connect()
                socket = s; input = s.inputStream; output = s.outputStream
                return@withContext
            } catch (e: Exception) {
                last = e
                try { s?.close() } catch (_: Exception) {}
            }
        }
        throw IOException("Bluetooth connect failed: ${last?.message}")
    }

    override suspend fun send(cmd: String, timeoutMs: Long): String = withContext(Dispatchers.IO) {
        val ins = input ?: throw IOException("not connected")
        val outs = output ?: throw IOException("not connected")
        val buf = ByteArray(256)
        while (ins.available() > 0) ins.read(buf)                  // drop stale bytes
        outs.write("$cmd\r".toByteArray(Charsets.US_ASCII)); outs.flush()
        val sb = StringBuilder()
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val n = ins.available()
            if (n > 0) {
                val k = ins.read(buf, 0, minOf(n, buf.size))
                sb.append(String(buf, 0, k, Charsets.US_ASCII))
                if (sb.contains('>')) break
            } else delay(8)
        }
        sb.toString()
    }

    override fun close() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null; input = null; output = null
    }
}
