package za.lc79.dash.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.wifi.KeyValues

/** rpm per km/h for each gear; saved on the device. Defaults are the user's measured 5-speed 79 V8 values. */
class GearTable(private val kv: KeyValues? = null) {
    companion object {
        val DEFAULT = listOf(123.2, 64.9, 38.6, 27.7, 23.2)
    }

    private val _ratios = MutableStateFlow(load())
    val ratios: StateFlow<List<Double>> = _ratios.asStateFlow()

    private fun load(): List<Double> {
        val parsed = kv?.get("ratios")?.split(',')?.mapNotNull { it.toDoubleOrNull() }
        return if (parsed != null && parsed.size in 3..8 && parsed.all { it > 3.0 }) parsed else DEFAULT
    }

    private fun save(l: List<Double>) { kv?.put("ratios", l.joinToString(",") { "%.2f".format(java.util.Locale.US, it) }) }

    fun set(gear: Int, ratio: Double) {
        val l = _ratios.value.toMutableList()
        if (gear !in 1..l.size) return
        l[gear - 1] = ratio
        _ratios.value = l; save(l)
    }

    fun setCount(n: Int) {
        val count = n.coerceIn(3, 8)
        val l = _ratios.value.toMutableList()
        while (l.size > count) l.removeAt(l.lastIndex)
        while (l.size < count) l += l.last() * 0.82                 // a plausible guess until the new top gear is captured
        _ratios.value = l; save(l)
    }

    fun reset() { _ratios.value = DEFAULT; save(DEFAULT) }
}

data class GearCaptureState(val gear: Int = 0, val active: Boolean = false, val progress: Float = 0f, val message: String = "")

/**
 * Learns one gear's ratio from live driving: hold a steady speed in that gear for [windowMs]; the median rpm/speed over
 * the window is stored, provided the readings were steady (10th-90th percentile spread within [maxSpread]).
 */
class GearCapture(
    private val table: GearTable,
    private val windowMs: Long = 8_000,
    private val minSpeed: Double = 8.0,
    private val maxSpread: Double = 0.06,
) {
    private val _state = MutableStateFlow(GearCaptureState())
    val state: StateFlow<GearCaptureState> = _state.asStateFlow()
    private var startedAt = 0L
    private var lastSample = -1L
    private val ratios = ArrayList<Double>()

    fun start(gear: Int, now: Long) {
        ratios.clear(); startedAt = now; lastSample = -1L
        _state.value = GearCaptureState(gear, true, 0f, "Hold a steady speed in gear $gear, clutch fully out...")
    }

    fun cancel() { _state.value = GearCaptureState(message = "Capture cancelled.") }

    /** Called with each fresh engine snapshot. */
    fun feed(now: Long, rpm: Double?, speed: Double?) {
        val st = _state.value
        if (!st.active) return
        if (rpm != null && speed != null && speed >= minSpeed && rpm > 500 && now - lastSample >= 300) {
            ratios += rpm / speed; lastSample = now
        }
        val progress = ((now - startedAt).toFloat() / windowMs).coerceIn(0f, 1f)
        if (now - startedAt < windowMs) { _state.value = st.copy(progress = progress); return }
        finish(st.gear)
    }

    private fun finish(gear: Int) {
        if (ratios.size < 6) {
            _state.value = GearCaptureState(gear, false, 1f, "Not enough readings: drive at 8 km/h or more in gear $gear and try again.")
            return
        }
        val s = ratios.sorted()
        val p10 = s[(s.size * 0.1).toInt()]; val p90 = s[(s.size * 0.9).toInt().coerceAtMost(s.lastIndex)]
        val median = s[s.size / 2]
        val spread = (p90 - p10) / median
        if (spread > maxSpread) {
            _state.value = GearCaptureState(gear, false, 1f, "Not steady enough (varied ${"%.0f".format(spread * 100)}%). Hold one gear and a steady speed, then try again.")
            return
        }
        table.set(gear, median)
        _state.value = GearCaptureState(gear, false, 1f, "Gear $gear saved: ${"%.1f".format(median)} rpm per km/h.")
    }
}
