package za.lc79.dash.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The AK7604 sound chip (chip code 8): 16 bands of -12..+12 dB. Found by reading com.tw.eq (TW-ALL.20230614).
 *   257,0,m       mode: 1 = own settings (below 6), 6..13 = presets
 *   257,b,g,c     band b = 1..16: gain g = 120 + 10 per dB, c = the filter values, worked out here; then 257,16+b,width*10
 *   257,n,v       the other settings, see [Knob]
 * In the answer a command from 34 up is found one byte lower. The own band values are kept by this app: that the radio
 * reports them (bytes 1..16) is likely but not proven.
 */
object Ak7604 {
    const val BANDS = 16
    const val MAX_DB = 12
    const val WIDTH = 22
    val HZ = intArrayOf(30, 60, 95, 150, 235, 375, 600, 860, 1100, 1500, 2400, 3800, 6000, 9500, 14000, 17000)
    val NAMES = listOf("30", "60", "95", "150", "235", "375", "600", "860", "1.1k", "1.5k", "2.4k", "3.8k", "6k", "9.5k", "14k", "17k")
    val BASS_HZ = listOf("Off", "50", "63", "80", "100", "125", "160", "200")
    val SUB_HZ = listOf("25", "32", "40", "50", "63", "80", "100", "125", "160", "200", "250")
    val CUT_HZ = listOf("Off", "25", "32", "40", "50", "63", "80", "100", "125", "160", "200", "250")
    val TIMBRES = listOf("Sharp", "Slow", "Short sharp", "Short slow")
    val SPEAKERS = listOf("Front left", "Front right", "Rear left", "Rear right", "Centre")
    val VOLUMES = listOf(Knob.VOL_FL, Knob.VOL_FR, Knob.VOL_RL, Knob.VOL_RR, Knob.VOL_C)
    val DELAYS = listOf(Knob.DELAY_FL, Knob.DELAY_FR, Knob.DELAY_RL, Knob.DELAY_RR, Knob.DELAY_C)
    /** Bit of each speaker in [Knob.PHASE]; set = reversed. Bit 4 is not used. */
    val PHASE_BITS = listOf(0, 1, 2, 3, 5)
    /** Delays that make the sound of all speakers arrive together at a seat; the numbers of the radio's own screen. */
    val SEATS = listOf(
        "Whole car" to listOf(0, 0, 0, 0, 0), "Front left" to listOf(5, 1, 3, 0, 0), "Front right" to listOf(1, 5, 0, 3, 0),
        "Rear left" to listOf(2, 0, 9, 3, 0), "Rear middle" to listOf(0, 0, 4, 4, 0), "Rear right" to listOf(0, 2, 3, 9, 0),
    )
    val FLAT = List(BANDS) { 0 }

    /** The curves the radio's own screen draws for its presets, in the order of [EqUi.PRESETS]. */
    val PRESETS = listOf(
        FLAT,
        listOf(5, 3, 2, 2, 0, -1, -1, 0, 0, 0, 1, 1, 1, 3, 5, 4),
        listOf(1, 2, 2, 3, 3, 1, 0, -1, 0, -1, 0, 1, 2, 3, 5, 4),
        listOf(2, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 3, 4, 3),
        listOf(5, 4, 5, 5, 0, -3, 0, 1, 2, 1, 1, 2, 3, 5, 5, -2),
        listOf(-4, -2, 1, 0, 0, -1, 0, 0, 0, 0, 0, -1, 1, 2, 2, 3),
        listOf(-5, -3, -1, 0, 1, 3, 4, 3, 3, 3, 4, 2, 0, -1, -3, -5),
        listOf(7, 6, 5, 4, 2, 0, 0, 0, -1, -1, -1, 0, 1, 4, 7, 7),
    )

    fun modeOut(ui: Int) = if (ui in 1..8) ui + 5 else 1
    fun modeIn(b: Int) = when { b < 6 -> EQ_CUSTOM; b <= 13 -> b - 5; else -> 0 }

    /** Filter values of [band] 1..16 as the chip wants them: a peaking filter at 48 kHz, in 48 bits for the low bands, 24 for the rest. */
    fun filter(band: Int, db: Int, width: Double = WIDTH / 10.0): ByteArray {
        val w = 2 * PI * HZ[band - 1] / 48000
        val cs = cos(w)
        val alpha = sin(w) / (width * 2)
        val amp = 10.0.pow(db / 40.0)
        val n = alpha / amp + 1
        val values = doubleArrayOf((1 - amp * alpha) / n, cs * -2 / n, -(1 - alpha / amp) / n, cs * 2 / n, (amp * alpha + 1) / n)
        val out = ByteArray(30)
        var at = 0
        fun put(v: Int) { out[at++] = (v shr 16).toByte(); out[at++] = (v shr 8).toByte(); out[at++] = v.toByte() }
        for (x in values) {
            if (band <= 8) {
                var v = (x * 16384).coerceIn(-32768.0, 32767.99998474)
                if (v < 0) v += 65536
                put(v.coerceIn(0.0, 65535.0).toInt() * 256)
                put(((v - floor(v)) * 8388608 + 0.5).coerceIn(0.0, 8388607.0).toInt())
            } else {
                var v = (x * 4194304).coerceIn(-8388608.0, 8388607.0)
                if (v < 0) v += 16777216
                put((v + 0.5).coerceIn(0.0, 16777215.0).toInt())
            }
        }
        return out
    }

    /** Speaker volumes front left, front right, rear left, rear right for a listening point; as the radio's own screen does it. */
    fun speakers(balance: Int, fader: Int): List<Int> {
        val x = balance - EQ_CENTRE
        val y = fader - EQ_CENTRE
        val side = 9 - abs(x)
        val end = 9 - abs(y)
        val far = 9 - sqrt((x * x + y * y).toDouble()).toInt().coerceAtMost(9)
        return if (y <= 0) { if (x >= 0) listOf(side, 9, far, end) else listOf(9, side, end, far) }
        else { if (x >= 0) listOf(far, end, side, 9) else listOf(end, far, 9, side) }
    }

    /** The balance and fader that give these volumes, or null when they were set one by one. */
    fun point(speakers: List<Int>): Pair<Int, Int>? {
        for (f in 0..EQ_EDGE) for (b in 0..EQ_EDGE) if (speakers(b, f) == speakers) return b to f
        return null
    }

    /** [own] are the bands kept by this app, used when the radio is in its own settings. */
    fun parse(b: ByteArray?, own: List<Int>): EqUi? {
        if (b == null || b.size < 55) return null
        fun v(i: Int, max: Int) = (b[i].toInt() and 255).coerceAtMost(max)
        val mode = modeIn(v(0, 255))
        val knobs = Knob.entries.associateWith { v(it.command - 1, 255) / it.scale }.mapValues { (k, x) -> x.coerceAtMost(k.max) }
        return Wide(PRESETS.getOrNull(mode - 1) ?: own, knobs).let { w ->
            EqUi(EqUi.State.READY, mode, fader = w.point?.second ?: EQ_CENTRE, balance = w.point?.first ?: EQ_CENTRE, wide = w)
        }
    }
}

/** A setting of the AK7604 from 0 to [max]: sent as 257,[command],value*[scale]. [rest] is its value after a reset. */
enum class Knob(val command: Int, val max: Int, val scale: Int = 1, val rest: Int = 0) {
    TREBLE(34, 3), PRESS(35, 2), VOICE(36, 3), LOUD(37, 2), SUB(38, 12, 10), SUB_HZ(39, 10), BASS(40, 12, 10), BASS_HZ(41, 7),
    /** Bass filter of the four speakers and of the centre one. */
    CUT(42, 11, 10), CUT_C(43, 11, 10),
    PHASE(44, 63),
    VOL_FL(45, 9, rest = 9), VOL_FR(46, 9, rest = 9), VOL_RL(47, 9, rest = 9), VOL_RR(48, 9, rest = 9), VOL_C(49, 9, rest = 9),
    /** Steps of half a millisecond. */
    DELAY_FL(50, 10), DELAY_FR(51, 10), DELAY_RL(52, 10), DELAY_RR(53, 10), DELAY_C(54, 10),
    TIMBRE(55, 3),
}

/** The settings of the AK7604: [db] per band and the [knobs]. */
data class Wide(val db: List<Int> = Ak7604.FLAT, val knobs: Map<Knob, Int> = emptyMap()) {
    operator fun get(k: Knob) = knobs[k] ?: k.rest
    /** Balance and fader of the speaker volumes, null when they were set one by one. */
    val point by lazy { Ak7604.point(Ak7604.VOLUMES.take(4).map { get(it) }) }
    fun reversed(speaker: Int) = get(Knob.PHASE) shr Ak7604.PHASE_BITS[speaker] and 1 == 1
}
