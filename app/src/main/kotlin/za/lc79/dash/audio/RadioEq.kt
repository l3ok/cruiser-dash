package za.lc79.dash.audio

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val EQ_FLAT = 7
const val EQ_MAX = 14
const val EQ_CENTRE = 9
const val EQ_EDGE = 18
const val EQ_CUSTOM = 16

/** One tone band. [gain] 0..14 with 7 = flat, [freq] one of four centre frequencies, [width] the filter width. */
data class EqBand(val gain: Int = EQ_FLAT, val freq: Int = 0, val width: Int = 0)

/**
 * The radio's sound settings. [mode] 1..8 = preset, 16/17 = own settings. [loud] 0..3. [sub] 0 = filter off, 1..4.
 * [fader] 0 = front .. 18 = rear, [balance] 0 = left .. 18 = right.
 */
data class EqUi(
    val state: State = State.ASKING, val mode: Int = 0, val bands: List<EqBand> = FLAT,
    val loud: Int = 0, val sub: Int = 0, val fader: Int = EQ_CENTRE, val balance: Int = EQ_CENTRE,
) {
    /** ASKING: no answer yet. NO_ANSWER: the radio did not reply. OTHER: a sound chip whose commands are not known here. */
    enum class State { ASKING, READY, NO_ANSWER, OTHER }
    val custom get() = mode == 16 || mode == 17

    companion object {
        val FLAT = listOf(EqBand(EQ_FLAT, 2, 2), EqBand(EQ_FLAT, 1, 2), EqBand(EQ_FLAT, 1, 1))
        val PRESETS = listOf("Normal", "Jazz", "Pop", "Classical", "Rock", "Soft", "Vocal", "Metal")
        val FREQS = listOf(listOf("60", "80", "100", "120"), listOf("500", "1k", "1.5k", "2k"), listOf("7.5k", "10k", "12.5k", "15k"))
        val SUBS = listOf("Off", "55", "85", "120", "160")
    }
}

/**
 * Equaliser of the radio's amplifier controller, so it also covers the FM tuner. Found by reading com.tw.eq
 * (TW-ALL.20230614): 257,255 asks for the settings and message 257 brings them as bytes; 257,n,v sets byte n.
 *   0 mode · 1-3 gain of bass, mid, treble · 5 loudness · 6 fader · 7 balance · 8-10 centre frequency · 11 subwoofer
 *   filter · 12-14 filter width
 * That app has other screens for other sound chips, where the same numbers mean something else. The chip is the fourth
 * character of the fourth part of the controller version (message 266). Nothing is set unless it is the kind above.
 */
class RadioEq(private val link: Link = TwLink(), private val version: () -> String = ::twVersion, private val now: () -> Long = SystemClock::elapsedRealtime) {
    /** The vendor connection, replaceable in tests. */
    interface Link {
        fun open(onMessage: (Int, Int, Any?) -> Unit): Boolean
        fun write(a: Int): Int
        fun write(a: Int, b: Int)
        fun write(a: Int, b: Int, c: Int)
    }

    private val _ui = MutableStateFlow(EqUi())
    val ui: StateFlow<EqUi> = _ui.asStateFlow()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var opened = false
    private var known = false
    private var quietUntil = 0L
    private val reread = Runnable { ask() }
    private val giveUp = Runnable { if (_ui.value.state == EqUi.State.ASKING) _ui.value = _ui.value.copy(state = EqUi.State.NO_ANSWER) }

    /** Called when the equaliser is shown: connects if needed and reads the settings again. */
    fun refresh() {
        if (_ui.value.state == EqUi.State.OTHER) return
        if (_ui.value.state == EqUi.State.NO_ANSWER) _ui.value = _ui.value.copy(state = EqUi.State.ASKING)
        if (!opened) opened = link.open(::onMessage)
        if (!opened) { _ui.value = _ui.value.copy(state = EqUi.State.NO_ANSWER); return }
        if (known) ask()
        else if (link.write(65521) == 35) { _ui.value = _ui.value.copy(state = EqUi.State.OTHER); return }   // add-on sound processor
        else link.write(266, 255)
        main.removeCallbacks(giveUp); main.postDelayed(giveUp, 3_000)
    }

    private fun ask() = link.write(257, 255)

    internal fun onMessage(what: Int, a1: Int, obj: Any?) {
        when (what) {
            266 -> {
                if (known || a1 != 0) return
                val chip = chip(obj as? String) ?: return
                if (supported(chip, version())) { known = true; ask() } else _ui.value = _ui.value.copy(state = EqUi.State.OTHER)
            }
            257 -> {
                if (!known || now() < quietUntil) return                       // an answer from before the last change
                parse(obj as? ByteArray)?.let { _ui.value = it }
            }
        }
    }

    // ------------------------------------------------------------------------------------ commands
    fun preset(mode: Int) { if (mode in 1..8 || mode == EQ_CUSTOM) set({ it.copy(mode = mode) }) { link.write(257, 0, mode) } }
    fun gain(band: Int, v: Int) = band(band) { it.copy(gain = v.coerceIn(0, EQ_MAX)) }
    fun freq(band: Int, v: Int) = band(band) { it.copy(freq = v.coerceIn(0, 3)) }
    fun loud(v: Int) { val x = v.coerceIn(0, 3); set({ it.copy(loud = x) }) { link.write(257, 5, x) } }
    fun sub(v: Int) { val x = v.coerceIn(0, 4); set({ it.copy(sub = x) }) { link.write(257, 11, x) } }
    fun balance(v: Int) { val x = v.coerceIn(0, EQ_EDGE); set({ it.copy(balance = x) }) { link.write(257, 7, x) } }
    fun fader(v: Int) { val x = v.coerceIn(0, EQ_EDGE); set({ it.copy(fader = x) }) { link.write(257, 6, x) } }
    /** Own settings, all bands flat. */
    fun flat() = own(EqUi.FLAT)

    private fun band(i: Int, change: (EqBand) -> EqBand) {
        val u = _ui.value
        val b = u.bands.getOrNull(i) ?: return
        val n = change(b)
        if (n == b) return
        val all = u.bands.toMutableList().also { it[i] = n }
        // A preset cannot be changed: go on from it in the own settings, which need all bands.
        if (!u.custom) own(all) else set({ it.copy(bands = all) }) { send(i, n) }
    }

    private fun own(all: List<EqBand>) {
        val mode = if (_ui.value.custom) _ui.value.mode else EQ_CUSTOM
        set({ it.copy(mode = mode, bands = all) }) { link.write(257, 0, mode); all.forEachIndexed(::send) }
    }

    private fun send(i: Int, b: EqBand) { link.write(257, 1 + i, b.gain); link.write(257, 8 + i, b.freq); link.write(257, 12 + i, b.width) }

    private inline fun set(change: (EqUi) -> EqUi, write: () -> Unit) {
        if (_ui.value.state != EqUi.State.READY) return
        _ui.value = change(_ui.value)
        write()
        quietUntil = now() + 500
        main.removeCallbacks(reread); main.postDelayed(reread, 700)            // show what the radio made of it
    }

    companion object {
        fun chip(mcu: String?): Int? = mcu?.split("-")?.getOrNull(3)?.getOrNull(3)?.digitToIntOrNull(16)

        /** The same choice as com.tw.eq makes for its ASP3702 screen. */
        fun supported(chip: Int, version: String) = chip !in listOf(3, 6, 7, 8) && "TS18." in version && "V12." !in version && "V8.1." !in version

        fun parse(b: ByteArray?): EqUi? {
            if (b == null || b.size < 15) return null
            fun v(i: Int, max: Int) = (b[i].toInt() and 255).coerceAtMost(max)
            return EqUi(EqUi.State.READY, v(0, 255), List(3) { EqBand(v(1 + it, EQ_MAX), v(8 + it, 3), v(12 + it, if (it == 2) 1 else 3)) },
                v(5, 3), v(11, 4), v(6, EQ_EDGE), v(7, EQ_EDGE))
        }

        private fun twVersion(): String = try {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "ro.tw.version") as? String ?: ""
        } catch (_: Throwable) { "" }
    }
}

/** android.tw.john.TWUtil by reflection; on a radio without it [open] is false. */
private class TwLink : RadioEq.Link {
    private var util: Any? = null
    private val int = Int::class.javaPrimitiveType

    override fun open(onMessage: (Int, Int, Any?) -> Unit): Boolean = try {
        val cls = Class.forName("android.tw.john.TWUtil")
        val u = cls.getConstructor().newInstance()
        if (cls.getMethod("open", ShortArray::class.java).invoke(u, shortArrayOf(257, 266)) != 0) false
        else {
            cls.getMethod("start").invoke(u)
            val h = Handler(Looper.getMainLooper(), Handler.Callback { onMessage(it.what, it.arg1, it.obj); true })
            cls.getMethod("addHandler", String::class.java, Handler::class.java).invoke(u, "CruiserDashEq", h)
            util = u
            true
        }
    } catch (_: Throwable) { false }

    private fun call(vararg v: Int): Int = try {
        val u = util
        u?.javaClass?.getMethod("write", *Array(v.size) { int })?.invoke(u, *v.toTypedArray()) as? Int ?: -1
    } catch (_: Throwable) { -1 }

    override fun write(a: Int) = call(a)
    override fun write(a: Int, b: Int) { call(a, b) }
    override fun write(a: Int, b: Int, c: Int) { call(a, b, c) }
}
