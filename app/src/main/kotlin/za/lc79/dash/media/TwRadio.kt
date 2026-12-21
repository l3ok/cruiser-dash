package za.lc79.dash.media

import android.os.Handler
import android.os.Looper
import android.os.Message
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import za.lc79.dash.wifi.KeyValues

data class TwStation(val freq: Int, val name: String, val band: Int = 0)

data class TwUi(
    val available: Boolean = false, val status: String = "", val band: Int = 0, val freq: Int = 0, val ps: String = "",
    val signal: Int = 0, val searching: Boolean = false, val scanning: Boolean = false, val scanNote: String = "",
    val presets: List<TwStation> = emptyList(), val found: List<TwStation> = emptyList(), val msgs: Int = 0, val audioOn: Boolean = false,
) {
    val active: Boolean get() = available && freq > 0
    fun freqText(f: Int = freq, b: Int = band) = if (b == 2) "$f kHz" else "%.1f MHz".format(java.util.Locale.US, f / 100.0)
    val bandText: String get() = when (band) { 0 -> "FM1"; 1 -> "FM2"; 2 -> "AM"; else -> "?" }
}

/**
 * The head unit's FM/AM tuner, driven the way the factory "Radio" app (com.tw.radio) does it: through the vendor class
 * android.tw.john.TWUtil (found by reading that app's code). Everything is by reflection, so on a radio without that class
 * the tuner simply reports "not available" and the rest of the app is untouched.
 *
 * Messages from the tuner (what / arg1 / arg2 / obj): 1025 = status (arg1 0 flags, 1 band, 2 frequency + RDS name,
 * 3 signal, 4 current preset), 1026 = one stored preset (arg1 low byte slot, arg2 frequency, obj name).
 * Commands (write): 1025,1,x seek prev/next; 1025,2,x step; 1025,5,band; 1025,0,0 auto-store search; 1026,255,freq tune;
 * 1026,slot,band recall a preset; 40448,1 + 40465,192,1 take the tuner/audio, 40465,192,128 give it back.
 */
class TwRadio(private val scope: CoroutineScope, private val kv: KeyValues) {
    private val main = Handler(Looper.getMainLooper(), Handler.Callback { handle(it.what, it.arg1, it.arg2, it.obj); true })
    private val _ui = MutableStateFlow(TwUi(found = load()))
    val ui: StateFlow<TwUi> = _ui.asStateFlow()
    private var util: Any? = null
    private var w1: java.lang.reflect.Method? = null
    private var w2: java.lang.reflect.Method? = null
    private var w3: java.lang.reflect.Method? = null
    private var flags = 0
    private val presets = arrayOfNulls<TwStation>(18)
    private var scanJob: Job? = null
    private var audioOn = false

    private fun load(): List<TwStation> = kv.get("twfound").orEmpty().lines().mapNotNull {
        val p = it.split("|"); val f = p.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
        TwStation(f, p.getOrElse(1) { "" }, p.getOrNull(2)?.toIntOrNull() ?: 0)
    }
    private fun save(l: List<TwStation>) { kv.put("twfound", l.joinToString("\n") { "${it.freq}|${it.name.replace('|', ' ')}|${it.band}" }) }

    /** Connects to the tuner service. Returns null on success, else why not (shown on the RADIO tab). */
    @Synchronized
    fun open(): String? {
        if (util != null) return null
        return try {
            val cls = Class.forName("android.tw.john.TWUtil")
            val u = cls.getConstructor(Int::class.javaPrimitiveType).newInstance(1)
            val modules = shortArrayOf(513, 515, 769, 1025, 1026, 1028, 1029, 1030, -25088, -25087)
            val rc = cls.getMethod("open", ShortArray::class.java).invoke(u, modules) as? Int ?: -1
            if (rc != 0) { _ui.value = _ui.value.copy(available = false, status = "Tuner service refused the connection (code $rc)."); return "refused ($rc)" }
            cls.getMethod("start").invoke(u)
            cls.getMethod("addHandler", String::class.java, Handler::class.java).invoke(u, "CruiserDash", main)
            w1 = cls.getMethod("write", Int::class.javaPrimitiveType)
            w2 = cls.getMethod("write", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            w3 = cls.getMethod("write", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            util = u
            _ui.value = _ui.value.copy(available = true, status = "Tuner connected.")
            scope.launch(Dispatchers.IO) {
                // what the factory app sends when it opens: ask the tuner for its whole state
                w3(266, 255, 0); w2(769, 255); w2(1030, 0); w2(1025, 255); w2(1028, 255); w2(515, 255)
            }
            null
        } catch (e: Throwable) {
            val t = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            val msg = "Tuner interface not available: ${t.javaClass.simpleName} ${t.message.orEmpty().take(120)}"
            _ui.value = _ui.value.copy(available = false, status = msg)
            msg
        }
    }

    @Synchronized
    fun close() {
        scanJob?.cancel()
        val u = util ?: return
        try {
            if (audioOn) w3(40465, 192, 128)
            u.javaClass.getMethod("removeHandler", String::class.java).invoke(u, "CruiserDash")
        } catch (_: Throwable) {}
        audioOn = false
        util = null
    }

    private fun w2(a: Int, b: Int) { try { w2?.invoke(util, a, b) } catch (_: Throwable) {} }
    private fun w3(a: Int, b: Int, c: Int) { try { w3?.invoke(util, a, b, c) } catch (_: Throwable) {} }

    /** Takes over the tuner and its audio, the way the factory app does when it comes to the front. */
    private fun audio(): Boolean {
        if (util == null && open() != null) return false
        if (!audioOn) { w2(40448, 1); w3(40465, 192, 1); audioOn = true; _ui.value = _ui.value.copy(audioOn = true) }
        return true
    }

    // ------------------------------------------------------------------------------------ commands
    fun seek(next: Boolean) { if (!audio()) return; w3(1025, 1, if (next) 1 else 0) }
    fun step(up: Boolean) { if (!audio()) return; w3(1025, 2, if (up) 1 else 0) }
    fun setBand(b: Int) { if (!audio()) return; w3(1025, 5, b.coerceIn(0, 2)) }
    fun tune(freq: Int) { if (!audio()) return; w3(1026, 255, freq) }
    fun preset(slot: Int) { if (!audio()) return; w3(1026, slot, _ui.value.band) }
    fun autoStore() { if (!audio()) return; w3(1025, 0, 0) }
    fun off() { w3(40465, 192, 128); audioOn = false; _ui.value = _ui.value.copy(audioOn = false) }
    /** Back to the last station (used by the RADIO source button). */
    fun resume() { if (!audio()) return; val f = _ui.value.freq.takeIf { it > 0 } ?: kv.get("twlast")?.toIntOrNull() ?: 0; if (f > 0) tune(f) }

    /**
     * Finds stations by seeking from the bottom of the band: each stop waits for the RDS station name, then the next seek
     * runs until the frequency wraps round. The result (frequency + name) is kept for next time.
     */
    fun scan() {
        if (scanJob?.isActive == true || !audio()) return
        scanJob = scope.launch {
            val band = _ui.value.band
            val found = ArrayList<TwStation>()
            _ui.value = _ui.value.copy(scanning = true, scanNote = "Scanning…", found = emptyList())
            tune(if (band == 2) 522 else 8750); delay(2000)
            var stalls = 0
            var step = 0
            while (step++ < 120 && stalls < 2) {
                val start = _ui.value.freq
                note("scan: seek from ${_ui.value.freq}"); seek(true)
                // 1. the tuner sweeps: wait until the frequency starts moving
                var t = 0
                while (t < 8000 && _ui.value.freq == start) { delay(200); t += 200 }
                if (_ui.value.freq == start) { stalls++; continue }
                // 2. ...and until it has stayed on one frequency for 1.5 s (a seek reports every step on the way)
                var last = _ui.value.freq; var stable = 0; t = 0
                while (t < 25000 && stable < 1500) { delay(250); t += 250; val f = _ui.value.freq; if (f == last) stable += 250 else { last = f; stable = 0 } }
                // 3. RDS names arrive a few seconds after tuning
                var n = 0
                while (n < 5000 && _ui.value.ps.isBlank()) { delay(250); n += 250 }
                delay(600)
                val u = _ui.value
                if (found.isNotEmpty() && u.freq <= found.last().freq) break            // wrapped round to the bottom
                if (found.any { it.freq == u.freq }) break
                note("scan: stored ${u.freq} \"${u.ps}\"")
                found += TwStation(u.freq, u.ps.trim(), u.band)
                _ui.value = u.copy(found = found.toList(), scanNote = "Scanning… ${found.size} found (${u.freqText()})")
            }
            save(_ui.value.found)
            _ui.value = _ui.value.copy(scanning = false, scanNote = "Scan done: ${_ui.value.found.size} stations" + if (stalls >= 2) " (tuner stopped moving)" else "")
        }
    }
    fun stopScan() { scanJob?.cancel(); _ui.value = _ui.value.copy(scanning = false, scanNote = "Scan stopped") }

    // ------------------------------------------------------------------------------------ incoming
    private val trace = java.util.ArrayDeque<String>()
    private fun note(t: String) { synchronized(trace) { trace.addLast(java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date()) + " " + t); while (trace.size > 300) trace.removeFirst() } }
    /** Last 300 messages and scan decisions, for the probe report (so a misbehaving scan can be diagnosed). */
    fun traceText(): String = synchronized(trace) { trace.joinToString("\n") }

    internal fun handle(what: Int, a1: Int, a2: Int, obj: Any?) {
        note("rx what=$what a1=$a1 a2=$a2 obj=${(obj as? String)?.let { "\"$it\"" } ?: obj}")
        var u = _ui.value.copy(msgs = _ui.value.msgs + 1)
        when (what) {
            1025 -> u = when (a1) {
                0 -> { flags = a2; u.copy(searching = flags and 128 != 0) }
                1 -> u.copy(band = a2)
                2 -> {
                    if (a2 > 0) kv.put("twlast", a2.toString())
                    val name = (obj as? String)?.trim().orEmpty()
                    val isFillIn = u.scanning && a2 != u.freq && name.isNotBlank() && u.found.any { it.freq == a2 && it.name != name }
                    if (isFillIn) {
                        // a late RDS name for a frequency the scan has already moved past: fix the found list only —
                        // overwriting freq/ps here would look like the tuner jumped back, and stop the scan early
                        val f = u.found.map { if (it.freq == a2) it.copy(name = name) else it }
                        save(f)
                        u.copy(found = f)
                    } else {
                        val f = if (name.isNotBlank() && u.found.any { it.freq == a2 && it.name != name }) u.found.map { if (it.freq == a2) it.copy(name = name) else it }.also { save(it) } else u.found
                        u.copy(freq = a2, ps = name, found = f)
                    }
                }
                3 -> u.copy(signal = a2)
                else -> u
            }
            1026 -> {
                val slot = a1 and 255
                if (slot < presets.size) {
                    presets[slot] = if (a2 > 0) TwStation(a2, (obj as? String)?.trim().orEmpty(), (a1 shr 8) and 255) else null
                    u = u.copy(presets = presets.filterNotNull())
                }
            }
        }
        _ui.value = u
    }
}
