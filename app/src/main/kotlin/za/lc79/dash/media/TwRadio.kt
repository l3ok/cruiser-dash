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
 * Messages from the tuner (what / arg1 / arg2 / obj): 1025 = status (arg1 0 flags (64 = sweeping), 1 band, 2 frequency,
 * 3 signal, 4 current preset), 1028 = RDS (obj = station name, sometimes garbled), 1026 = one stored preset (arg1 low byte slot, arg2 frequency, obj name).
 * Commands (write): 1025,1,x seek and 1025,2,x step (x: 0 = up, 1 = down); 1025,5,band; 1025,0,0 auto-store search; 1026,255,freq tune;
 * 1026,slot,band recall a preset; 40448,1 + 40465,192,1 take the tuner/audio, 40465,192,129 (source 1 + 128) give it back.
 * 769 = the audio source now in use (arg1; 1 = this tuner): any other player that starts takes the source away.
 */
class TwRadio(private val scope: CoroutineScope, private val kv: KeyValues, private val fake: ((Int, Int, Int) -> Unit)? = null) {
    private val main = Handler(Looper.getMainLooper(), Handler.Callback { handle(it.what, it.arg1, it.arg2, it.obj); true })
    private val _ui = MutableStateFlow(TwUi(found = load()))
    val ui: StateFlow<TwUi> = _ui.asStateFlow()
    private var util: Any? = null
    private var w1: java.lang.reflect.Method? = null
    private var w2: java.lang.reflect.Method? = null
    private var w3: java.lang.reflect.Method? = null
    @Volatile private var flags = 0
    private val presets = arrayOfNulls<TwStation>(18)
    private var scanJob: Job? = null
    private var audioOn = false
    /** The driver chose the radio and nothing else has been chosen since. */
    @Volatile private var wanted = false
    private var claimJob: Job? = null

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
            if (audioOn) w3(40465, 192, SOURCE + 128)
            u.javaClass.getMethod("removeHandler", String::class.java).invoke(u, "CruiserDash")
        } catch (_: Throwable) {}
        audioOn = false
        util = null
    }

    private fun w2(a: Int, b: Int) { if (fake != null) { fake.invoke(a, b, 0); return }; try { w2?.invoke(util, a, b) } catch (_: Throwable) {} }
    private fun w3(a: Int, b: Int, c: Int) { if (fake != null) { fake.invoke(a, b, c); return }; try { w3?.invoke(util, a, b, c) } catch (_: Throwable) {} }

    /** Takes over the tuner and its audio, the way the factory app does when it comes to the front. */
    private fun audio(): Boolean {
        if (fake == null && util == null && open() != null) return false
        wanted = true
        if (!audioOn) claim()
        return true
    }

    private fun claim() { note("claim the audio"); w2(40448, 1); w3(40465, 192, SOURCE); setAudio(true) }

    private fun setAudio(on: Boolean) { audioOn = on; edit { it.copy(audioOn = on) } }

    /** Another player is taking over: the audio has to be claimed again next time. */
    fun yielded() { wanted = false; claimJob?.cancel(); setAudio(false) }

    // ------------------------------------------------------------------------------------ commands
    fun seek(next: Boolean) { if (!audio()) return; w3(1025, 1, if (next) 0 else 1) }
    fun step(up: Boolean) { if (!audio()) return; w3(1025, 2, if (up) 0 else 1) }
    fun setBand(b: Int) { if (!audio()) return; w3(1025, 5, b.coerceIn(0, 2)) }
    fun tune(freq: Int) { if (!audio()) return; w3(1026, 255, freq) }
    fun preset(slot: Int) { if (!audio()) return; w3(1026, slot, _ui.value.band) }
    fun autoStore() { if (!audio()) return; w3(1025, 0, 0) }
    fun off() { w3(40465, 192, SOURCE + 128); yielded() }
    /**
     * Back to the last station (used by the RADIO source button). Always claims the audio, also when it seems to be ours,
     * and checks twice that it stayed ours: the player that was just paused can still hold on to it for a moment.
     */
    fun resume() {
        if (fake == null && util == null && open() != null) return
        wanted = true; claim()
        val f = _ui.value.freq.takeIf { it > 0 } ?: kv.get("twlast")?.toIntOrNull() ?: 0
        if (f > 0) tune(f)
        claimJob?.cancel()
        claimJob = scope.launch { for (ms in listOf(800L, 1700L)) { delay(ms); if (wanted && !audioOn) claim() } }
    }

    @Synchronized private fun edit(f: (TwUi) -> TwUi) { _ui.value = f(_ui.value) }

    /**
     * Finds stations by seeking through the band until the tuner comes round to where it started. Each stop waits for the
     * RDS name. The result (frequency + name, lowest first) is kept for next time.
     */
    fun scan() {
        if (scanJob?.isActive == true || !audio()) return
        scanJob = scope.launch {
            edit { it.copy(scanning = true, scanNote = "Scanning…", found = emptyList()) }
            tune(if (_ui.value.band == 2) 522 else 8750); delay(2000)
            val stops = ArrayList<Int>()
            var stalls = 0
            var step = 0
            while (step++ < 120 && stalls < 2) {
                val start = _ui.value.freq
                note("scan: seek from $start"); seek(true)
                var t = 0
                while (t < 8000 && _ui.value.freq == start) { delay(100); t += 100 }
                if (_ui.value.freq == start) { stalls++; continue }
                // A seek reports every step on the way: wait until it has stopped.
                var last = _ui.value.freq; var stable = 0; t = 0
                while (t < 45000 && (stable < 500 || flags and 64 != 0 && stable < 1500)) { delay(100); t += 100; val f = _ui.value.freq; if (f == last) stable += 100 else { last = f; stable = 0 } }
                if (roundTrip(stops, last)) { note("scan: back at $last, done"); break }
                stops += last
                t = 0
                while (t < 4000 && _ui.value.ps.isBlank()) { delay(100); t += 100 }
                delay(600)
                edit { u -> u.copy(found = (u.found + TwStation(last, if (u.freq == last) u.ps else "", u.band)).sortedBy { it.freq }, scanNote = "Scanning… ${stops.size} found (${u.freqText(last)})") }
                note("scan: stored $last \"${_ui.value.ps}\"")
            }
            save(_ui.value.found)
            edit { it.copy(scanning = false, scanNote = "Scan done: ${it.found.size} stations" + if (stalls >= 2) " (tuner stopped moving)" else "") }
        }
    }
    fun stopScan() { scanJob?.cancel(); save(_ui.value.found); edit { it.copy(scanning = false, scanNote = "Scan stopped") } }

    // ------------------------------------------------------------------------------------ incoming
    private val trace = java.util.ArrayDeque<String>()
    private fun note(t: String) { synchronized(trace) { trace.addLast(java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date()) + " " + t); while (trace.size > 300) trace.removeFirst() } }
    /** Last 300 messages and scan decisions, for the probe report (so a misbehaving scan can be diagnosed). */
    fun traceText(): String = synchronized(trace) { trace.joinToString("\n") }

    private val heard = HashMap<String, Int>()

    /** Weak reception garbles single letters ("XeartBT"), so the name heard most often on this frequency wins. */
    private fun named(u: TwUi, name: String): TwUi {
        if (name.isBlank() || u.freq <= 0) return u
        heard[name] = (heard[name] ?: 0) + 1
        val best = if (heard.getValue(name) > (heard[u.ps] ?: 0)) name else u.ps
        if (u.found.none { it.freq == u.freq && it.name != best }) return u.copy(ps = best)
        return u.copy(ps = best, found = u.found.map { if (it.freq == u.freq) it.copy(name = best) else it }.also { if (!u.scanning) save(it) })
    }

    @Synchronized
    internal fun handle(what: Int, a1: Int, a2: Int, obj: Any?) {
        note("rx what=$what a1=$a1 a2=$a2 obj=${(obj as? String)?.let { "\"$it\"" } ?: obj}")
        var u = _ui.value.copy(msgs = _ui.value.msgs + 1)
        when (what) {
            769 -> { audioOn = a1 == SOURCE; u = u.copy(audioOn = audioOn) }
            1025 -> u = when (a1) {
                0 -> { flags = a2; u.copy(searching = flags and 128 != 0) }
                1 -> u.copy(band = a2)
                2 -> {
                    if (a2 > 0) kv.put("twlast", a2.toString())
                    if (a2 != u.freq) { heard.clear(); u = u.copy(freq = a2, ps = "") }
                    named(u, (obj as? String)?.trim().orEmpty())
                }
                3 -> u.copy(signal = a2)
                else -> u
            }
            1028 -> u = named(u, (obj as? String)?.trim().orEmpty())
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

    private companion object { const val SOURCE = 1 }
}

/** True when a seek stopped where the scan has been: at a known station, or having turned back past the end of the band. */
internal fun roundTrip(stops: List<Int>, freq: Int): Boolean =
    freq in stops || stops.size >= 2 && (stops[1] > stops[0]) != (freq > stops.last())
