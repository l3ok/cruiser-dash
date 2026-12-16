package za.lc79.dash.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.wifi.KeyValues
import kotlin.math.abs

/**
 * Speed correction for bigger (or smaller) tyres. The ECU works out speed from the factory tyre size, so with larger
 * wheels PID 0x0D under-reads by the same percentage. [factor] multiplies the raw OBD speed; everything that depends on
 * the real speed (display, trip distance, L/100, range) uses it. Gear detection keeps the RAW speed: rpm and raw speed
 * both come off the drivetrain, so rpm per km/h per gear does not change with tyre size.
 *
 * AUTO learns the factor from GPS: only clean samples count (GPS-provider fix with Doppler speed, good accuracy, fresh,
 * above [MIN_KMH], and both speeds steady for [WINDOW_MS]); each is the ratio of the window-mean GPS speed to the
 * window-mean raw OBD speed, kept in a small persisted histogram whose median is the factor.
 */
enum class SpeedCalMode { AUTO, MANUAL, OFF }

/** One GPS fix, reduced to what the calibrator needs. [atMs] is on the same clock as the OBD timestamps (elapsedRealtime). */
data class GpsFix(
    val atMs: Long, val speedMps: Float, val hasSpeed: Boolean = true,
    val speedAccMps: Float? = null, val horizAccM: Float? = null, val provider: String = "gps",
)

data class SpeedCalUi(
    val mode: SpeedCalMode = SpeedCalMode.AUTO,
    /** The factor in use right now (1.0 until AUTO has enough samples). */
    val factor: Double = 1.0,
    /** What AUTO has measured so far, null while there are fewer than [SpeedCal.MIN_SAMPLES] samples. */
    val autoFactor: Double? = null,
    val manualPct: Double = 0.0,
    val samples: Int = 0,
    val needed: Int = SpeedCal.MIN_SAMPLES,
    val accepted: Int = 0,
    val lastGps: String = "no GPS fix yet",
    val lastReason: String = "",
    val rejects: String = "",
)

class SpeedCal(private val kv: KeyValues? = null) {
    companion object {
        const val MIN_SAMPLES = 40
        const val MAX_SAMPLES = 2000          // older samples decay so the factor follows tyre wear / a tyre change
        const val MIN_KMH = 40.0
        const val WINDOW_MS = 4_000L
        const val STEADY_KMH = 2.0
        const val MAX_FIX_AGE_MS = 2_000L
        const val MAX_SPEED_ACC_MPS = 0.7f
        const val MAX_HORIZ_ACC_M = 15f
        const val BIN_LO = 0.80
        const val BIN_W = 0.0025
        const val BINS = 200                  // 0.80 .. 1.30
        const val CLAMP_LO = 0.85
        const val CLAMP_HI = 1.25
        private const val NEVER = -1_000_000_000_000L
    }

    private val hist = IntArray(BINS)
    private var n = 0
    private var mode = SpeedCalMode.AUTO
    private var manualPct = 0.0
    private var accepted = 0
    private var lastGps = "no GPS fix yet"
    private var lastReason = ""
    private val rejectCounts = LinkedHashMap<String, Int>()
    private var lastSampleAt = NEVER

    private class Pt(val t: Long, val v: Double)
    private val obd = ArrayDeque<Pt>()
    private val gps = ArrayDeque<Pt>()

    @Volatile var factor: Double = 1.0
        private set

    private val _ui = MutableStateFlow(SpeedCalUi())
    val ui: StateFlow<SpeedCalUi> = _ui.asStateFlow()

    init { load(); publish() }

    // ------------------------------------------------------------------------------------ inputs
    /** Raw (uncorrected) OBD speed in km/h with its timestamp; called from the OBD snapshot loop. */
    @Synchronized
    fun noteObd(nowMs: Long, rawKmh: Double?) {
        if (rawKmh == null) return
        if (obd.isNotEmpty() && nowMs - obd.last().t < 150) return
        obd.addLast(Pt(nowMs, rawKmh))
        while (obd.isNotEmpty() && nowMs - obd.first().t > 2 * WINDOW_MS) obd.removeFirst()
    }

    /** One GPS fix; [nowMs] is the current elapsedRealtime. */
    @Synchronized
    fun onGps(nowMs: Long, fix: GpsFix) {
        val kmh = fix.speedMps * 3.6
        lastGps = buildString {
            append("%.0f km/h".format(java.util.Locale.US, kmh))
            append(" · ").append(fix.provider)
            append(" · speed acc ").append(fix.speedAccMps?.let { "%.2f m/s".format(java.util.Locale.US, it) } ?: "n/a")
            append(" · position acc ").append(fix.horizAccM?.let { "%.0f m".format(java.util.Locale.US, it) } ?: "n/a")
        }
        if (fix.provider == "gps" && fix.hasSpeed) {
            gps.addLast(Pt(fix.atMs, kmh))
            while (gps.isNotEmpty() && fix.atMs - gps.first().t > 2 * WINDOW_MS) gps.removeFirst()
        }
        val why = evaluate(nowMs, fix)
        if (why != null) reject(why) else lastReason = "sample accepted"
        publish()
    }

    private fun evaluate(nowMs: Long, fix: GpsFix): String? {
        if (mode != SpeedCalMode.AUTO) return "mode is ${mode.name}, not learning"
        if (fix.provider != "gps") return "fix is from '${fix.provider}', not GPS"
        if (!fix.hasSpeed) return "fix has no speed"
        if (nowMs - fix.atMs > MAX_FIX_AGE_MS) return "GPS fix is stale"
        val sa = fix.speedAccMps
        if (sa != null) { if (sa > MAX_SPEED_ACC_MPS) return "GPS speed accuracy poor (%.2f m/s)".format(java.util.Locale.US, sa) }
        else fix.horizAccM?.let { if (it > MAX_HORIZ_ACC_M) return "GPS position accuracy poor (%.0f m)".format(java.util.Locale.US, it) }
        val g = gps.filter { fix.atMs - it.t <= WINDOW_MS }
        val o = obd.filter { it.t in (fix.atMs - WINDOW_MS)..nowMs }
        if (g.size < 3) return "not enough GPS fixes yet"
        if (o.size < 6) return "not enough OBD speed readings"
        val gMean = g.map { it.v }.average()
        val oMean = o.map { it.v }.average()
        if (oMean < MIN_KMH || gMean < MIN_KMH) return "below ${MIN_KMH.toInt()} km/h"
        if (g.maxOf { it.v } - g.minOf { it.v } > STEADY_KMH) return "GPS speed not steady"
        if (o.maxOf { it.v } - o.minOf { it.v } > STEADY_KMH) return "OBD speed not steady"
        if (fix.atMs - lastSampleAt < WINDOW_MS) return "waiting for a fresh window"
        val ratio = gMean / oMean
        if (ratio < BIN_LO || ratio >= BIN_LO + BINS * BIN_W) return "ratio outside plausible range (%.3f)".format(java.util.Locale.US, ratio)
        lastSampleAt = fix.atMs
        addSample(ratio)
        return null
    }

    private fun addSample(ratio: Double) {
        hist[((ratio - BIN_LO) / BIN_W).toInt().coerceIn(0, BINS - 1)]++
        n++; accepted++
        if (n > MAX_SAMPLES) { for (i in 0 until BINS) hist[i] /= 2; n = hist.sum() }
        save(); recompute()
    }

    private fun reject(reason: String) {
        lastReason = reason
        val key = reason.substringBefore(" (")
        rejectCounts[key] = (rejectCounts[key] ?: 0) + 1
    }

    // ------------------------------------------------------------------------------------ results
    private fun median(): Double? {
        if (n < MIN_SAMPLES) return null
        var acc = 0
        val half = n / 2.0
        for (i in 0 until BINS) {
            if (acc + hist[i] >= half && hist[i] > 0) {
                val frac = (half - acc) / hist[i]
                return BIN_LO + (i + frac) * BIN_W
            }
            acc += hist[i]
        }
        return null
    }

    private fun recompute() {
        factor = when (mode) {
            SpeedCalMode.OFF -> 1.0
            SpeedCalMode.MANUAL -> (1.0 + manualPct / 100.0).coerceIn(CLAMP_LO, CLAMP_HI)
            SpeedCalMode.AUTO -> median()?.coerceIn(CLAMP_LO, CLAMP_HI) ?: 1.0
        }
    }

    private fun publish() {
        _ui.value = SpeedCalUi(
            mode, factor, median()?.coerceIn(CLAMP_LO, CLAMP_HI), manualPct, n, MIN_SAMPLES, accepted, lastGps, lastReason,
            rejectCounts.entries.sortedByDescending { it.value }.take(3).joinToString(" · ") { "${it.key} ${it.value}" },
        )
    }

    // ------------------------------------------------------------------------------------ user actions
    @Synchronized fun setMode(m: SpeedCalMode) { mode = m; kv?.put("mode", m.name); recompute(); publish() }

    @Synchronized fun nudgeManual(deltaPct: Double) {
        manualPct = (manualPct + deltaPct).coerceIn((CLAMP_LO - 1) * 100, (CLAMP_HI - 1) * 100)
        manualPct = Math.round(manualPct * 10) / 10.0
        kv?.put("manual", manualPct.toString()); recompute(); publish()
    }

    /** Keeps what AUTO measured as the manual value and switches to MANUAL. */
    @Synchronized fun freezeAuto() {
        median()?.let { manualPct = Math.round((it - 1.0) * 1000) / 10.0; kv?.put("manual", manualPct.toString()); setMode(SpeedCalMode.MANUAL) }
    }

    @Synchronized fun resetLearning() {
        hist.fill(0); n = 0; accepted = 0; rejectCounts.clear(); lastReason = ""; lastSampleAt = NEVER
        save(); recompute(); publish()
    }

    // ------------------------------------------------------------------------------------ persistence
    private fun save() { kv?.put("hist", hist.joinToString(",")) }

    private fun load() {
        val k = kv ?: return
        mode = k.get("mode")?.let { runCatching { SpeedCalMode.valueOf(it) }.getOrNull() } ?: SpeedCalMode.AUTO
        manualPct = k.get("manual")?.toDoubleOrNull()?.takeIf { abs(it) < 50 } ?: 0.0
        val parts = k.get("hist")?.split(',')?.mapNotNull { it.toIntOrNull()?.takeIf { v -> v >= 0 } }
        if (parts != null && parts.size == BINS) { for (i in 0 until BINS) hist[i] = parts[i]; n = hist.sum() }
        recompute()
    }
}
