package za.lc79.dash.audio

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.wifi.KeyValues

const val EQ_FLAT = 7
const val EQ_MAX = 14
const val EQ_CENTRE = 9
const val EQ_EDGE = 18
const val EQ_CUSTOM = 16

/** One tone band. [gain] 0..14 with 7 = flat, [freq] one of four centre frequencies, [width] the filter width. */
data class EqBand(val gain: Int = EQ_FLAT, val freq: Int = 0, val width: Int = 0)

/**
 * The radio's sound settings. [mode] 1..8 = preset, 16/17 = own settings. [loud] 0..3. [sub] 0 = filter off, 1..4.
 * [fader] 0 = front .. 18 = rear, [balance] 0 = left .. 18 = right. [wide] is set when the chip is the 16-band AK7604;
 * [bands] and [sub] then mean nothing.
 */
data class EqUi(
    val state: State = State.ASKING, val mode: Int = 0, val bands: List<EqBand> = FLAT,
    val loud: Int = 0, val sub: Int = 0, val fader: Int = EQ_CENTRE, val balance: Int = EQ_CENTRE,
    val wide: Wide? = null,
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
 * character of the fourth part of the controller version (message 266). Nothing is set unless it is the kind above or the
 * [Ak7604].
 */
class RadioEq(
    private val link: Link = TwLink(), private val version: () -> String = ::twVersion, private val now: () -> Long = SystemClock::elapsedRealtime,
    private val store: KeyValues? = null, private val log: (String) -> Unit = {},
) {
    /** The vendor connection, replaceable in tests. */
    interface Link {
        fun open(onMessage: (Int, Int, Any?) -> Unit): Boolean
        fun write(a: Int): Int
        fun write(a: Int, b: Int)
        fun write(a: Int, b: Int, c: Int)
        /** Null when the radio's library has no such call. */
        fun write(a: Int, b: Int, c: Int, d: ByteArray): Int?
    }
    enum class Kind { THREE, AK7604 }

    private val _ui = MutableStateFlow(EqUi())
    val ui: StateFlow<EqUi> = _ui.asStateFlow()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var opened = false
    private var kind: Kind? = null
    private var logged: String? = null
    private var ownDb = store?.get("ak7604")?.split(",")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == Ak7604.BANDS } ?: Ak7604.FLAT
    /** The chip has the bands of [ownDb]. False until they were sent since the equaliser was opened: the radio's own screen may have changed them. */
    private var sent = false
    private var pending = false
    private val burst = Runnable { sendAll() }
    private var quietUntil = 0L
    private val reread = Runnable { ask() }
    private val giveUp = Runnable { if (_ui.value.state == EqUi.State.ASKING) _ui.value = _ui.value.copy(state = EqUi.State.NO_ANSWER) }

    /** Called when the equaliser is shown: connects if needed and reads the settings again. */
    fun refresh() {
        if (_ui.value.state == EqUi.State.OTHER) return
        if (_ui.value.state == EqUi.State.NO_ANSWER) _ui.value = _ui.value.copy(state = EqUi.State.ASKING)
        if (!opened) opened = link.open(::onMessage)
        if (!opened) { _ui.value = _ui.value.copy(state = EqUi.State.NO_ANSWER); return }
        sent = false
        if (kind != null) ask()
        else if (link.write(65521) == 35) { log("equaliser: add-on sound processor"); _ui.value = _ui.value.copy(state = EqUi.State.OTHER); return }   // add-on sound processor
        else link.write(266, 255)
        main.removeCallbacks(giveUp); main.postDelayed(giveUp, 3_000)
    }

    private fun ask() = link.write(257, 255)

    internal fun onMessage(what: Int, a1: Int, obj: Any?) {
        when (what) {
            266 -> {
                if (kind != null || a1 != 0) return
                val chip = chip(obj as? String) ?: return
                kind = kind(chip, version())
                log("equaliser: sound chip $chip, ${kind ?: "not known here"}")
                if (kind != null) ask() else _ui.value = _ui.value.copy(state = EqUi.State.OTHER)
            }
            257 -> {
                if (kind == null || _ui.value.state == EqUi.State.OTHER || pending || now() < quietUntil) return   // an answer from before the last change
                val b = obj as? ByteArray
                val hex = b?.joinToString(" ") { "%02x".format(it) }
                if (hex != logged) { logged = hex; log("equaliser: radio reports $hex") }
                (if (kind == Kind.AK7604) Ak7604.parse(b, ownDb) else parse(b))?.let { _ui.value = it }
            }
        }
    }

    // ------------------------------------------------------------------------------------ commands
    fun preset(mode: Int) {
        if (mode !in 1..8 && mode != EQ_CUSTOM) return
        if (kind != Kind.AK7604) return set({ it.copy(mode = mode) }) { link.write(257, 0, mode) }
        if (mode == EQ_CUSTOM) return own16(ownDb)
        main.removeCallbacks(burst); pending = false
        wide({ it.copy(db = Ak7604.PRESETS[mode - 1]) }, mode) { link.write(257, 0, Ak7604.modeOut(mode)) }
    }

    /** [v] 0..14 on the three-band chip, 0..24 on the AK7604; the middle is flat. */
    fun gain(band: Int, v: Int) = if (kind == Kind.AK7604) gain16(band, v - Ak7604.MAX_DB) else band(band) { it.copy(gain = v.coerceIn(0, EQ_MAX)) }
    fun freq(band: Int, v: Int) = band(band) { it.copy(freq = v.coerceIn(0, 3)) }
    fun loud(v: Int) { if (kind != Kind.THREE) return; val x = v.coerceIn(0, 3); set({ it.copy(loud = x) }) { link.write(257, 5, x) } }
    fun sub(v: Int) { if (kind != Kind.THREE) return; val x = v.coerceIn(0, 4); set({ it.copy(sub = x) }) { link.write(257, 11, x) } }
    fun balance(v: Int) { val x = v.coerceIn(0, EQ_EDGE); if (kind == Kind.AK7604) place(x, _ui.value.fader) else set({ it.copy(balance = x) }) { link.write(257, 7, x) } }
    fun fader(v: Int) { val x = v.coerceIn(0, EQ_EDGE); if (kind == Kind.AK7604) place(_ui.value.balance, x) else set({ it.copy(fader = x) }) { link.write(257, 6, x) } }
    /** Own settings, all bands flat. */
    fun flat() = if (kind == Kind.AK7604) own16(Ak7604.FLAT) else own(EqUi.FLAT)

    // only on the AK7604
    fun turn(k: Knob, v: Int) = turn(mapOf(k to v))
    /** Sets several at once; only what changes is sent. */
    fun turn(to: Map<Knob, Int>) {
        val w = _ui.value.wide ?: return
        val new = to.mapValues { (k, v) -> v.coerceIn(0, k.max) }.filter { (k, v) -> w[k] != v }
        if (new.isEmpty()) return
        val n = w.copy(knobs = w.knobs + new)
        set({ it.copy(balance = n.point?.first ?: EQ_CENTRE, fader = n.point?.second ?: EQ_CENTRE, wide = n) }) { for ((k, v) in new) link.write(257, k.command, v * k.scale) }
    }

    private inline fun wide(change: (Wide) -> Wide, mode: Int = _ui.value.mode, write: () -> Unit) {
        val w = _ui.value.wide ?: return
        set({ it.copy(mode = mode, wide = change(w)) }, write)
    }

    private fun place(balance: Int, fader: Int) = turn(Ak7604.VOLUMES.zip(Ak7604.speakers(balance, fader)).toMap())

    private fun gain16(i: Int, v: Int) {
        val u = _ui.value
        val w = u.wide ?: return
        val x = v.coerceIn(-Ak7604.MAX_DB, Ak7604.MAX_DB)
        if (i !in w.db.indices || w.db[i] == x) return
        val all = w.db.toMutableList().also { it[i] = x }
        if (!u.custom) return own16(all)                                       // go on from the preset in the own settings
        keep(all)
        wide({ it.copy(db = all) }) { if (pending) Unit else if (sent) send16(i) else sendAll() }
    }

    /** The radio needs a moment after the change to the own settings before it takes the bands. */
    private fun own16(all: List<Int>) {
        if (_ui.value.state != EqUi.State.READY) return
        keep(all)
        wide({ it.copy(db = all) }, EQ_CUSTOM) { link.write(257, 0, Ak7604.modeOut(EQ_CUSTOM)) }
        pending = true
        main.removeCallbacks(reread); main.removeCallbacks(burst); main.postDelayed(burst, 500)
    }

    private fun keep(all: List<Int>) { ownDb = all; store?.put("ak7604", all.joinToString(",")) }

    private fun sendAll() { pending = false; sent = true; for (i in 0 until Ak7604.BANDS) if (!send16(i)) return; settle() }

    private fun send16(i: Int): Boolean {
        val r = link.write(257, i + 1, 120 + ownDb[i] * 10, Ak7604.filter(i + 1, ownDb[i]))
        if (r == null) {                                                       // better to say so than sliders that do nothing
            log("! equaliser: this radio has no call for the bands")
            _ui.value = _ui.value.copy(state = EqUi.State.OTHER)
            return false
        }
        link.write(257, i + 17, Ak7604.WIDTH)
        return true
    }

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
        settle()
    }

    private fun settle() {
        quietUntil = now() + 500
        main.removeCallbacks(reread); main.postDelayed(reread, 700)            // show what the radio made of it
    }

    companion object {
        fun chip(mcu: String?): Int? = mcu?.split("-")?.getOrNull(3)?.getOrNull(3)?.digitToIntOrNull(16)

        /** The same choice as com.tw.eq makes for its ASP3702 and AK7604 screens; null for every other chip. */
        fun kind(chip: Int, version: String): Kind? = when {
            "TS18." !in version -> null
            chip == 8 -> Kind.AK7604
            chip in listOf(3, 6, 7) || "V12." in version || "V8.1." in version -> null
            else -> Kind.THREE
        }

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
    override fun write(a: Int, b: Int, c: Int, d: ByteArray): Int? = try {
        util?.let { it.javaClass.getMethod("write", int, int, int, Any::class.java).invoke(it, a, b, c, d) as? Int ?: 0 }
    } catch (_: Throwable) { null }
}
