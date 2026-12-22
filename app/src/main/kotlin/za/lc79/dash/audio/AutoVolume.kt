package za.lc79.dash.audio

import kotlin.math.abs
import kotlin.math.roundToInt

const val MAX_VOLUME = 30

/** Volume that follows the speed: [minVol] at [startKmh], rising evenly to [maxVol] at [maxKmh] and above. */
data class AutoVolumeConfig(val on: Boolean = false, val startKmh: Int = 60, val maxKmh: Int = 120, val minVol: Int = 12, val maxVol: Int = 18) {
    /** Keeps the ranges the right way round whichever of the four values was changed. */
    fun fixed(): AutoVolumeConfig {
        val s = startKmh.coerceIn(5, 175); val v = minVol.coerceIn(1, MAX_VOLUME)
        return copy(startKmh = s, maxKmh = maxKmh.coerceIn(s + 5, 180), minVol = v, maxVol = maxVol.coerceIn(v, MAX_VOLUME))
    }

    fun volumeAt(kmh: Int): Float = minVol + (maxVol - minVol) * ((kmh - startKmh).toFloat() / (maxKmh - startKmh)).coerceIn(0f, 1f)
}

/**
 * Turns speed into volume steps. Pure logic, so it can be tested. One step per call, so changes fade instead of jumping.
 *
 * Below the start speed the volume is the driver's own; slowing down through it first brings the volume back to the minimum.
 * A change by hand while driving is kept as an offset on the curve until the next time below the start speed.
 */
class AutoVolume {
    private var active = false
    private var leaving = false
    private var base = 0
    private var offset = 0
    private var expected = -1
    private var setAt = 0L

    /** The volume to set now, or null to leave it alone. [volume] is what the radio last reported. */
    fun decide(now: Long, c: AutoVolumeConfig, kmh: Int?, volume: Int?, blocked: Boolean): Int? {
        if (!c.on || kmh == null || volume == null) { reset(); return null }
        if (blocked || volume == 0) { expected = -1; return null }                // muted or in a call: hands off, carry on afterwards
        if (now - setAt < SETTLE_MS && volume != expected) return null            // the radio has not confirmed the last step yet
        if (!active && !leaving && kmh < c.startKmh) return null
        if (kmh >= c.startKmh) {
            if (!active) { if (!leaving) offset = 0; active = true; leaving = false; base = c.volumeAt(kmh).roundToInt(); expected = -1 }
        } else if (active && kmh < c.startKmh - HYSTERESIS_KMH) { active = false; leaving = true; base = c.minVol; offset = 0; expected = -1 }

        if (expected >= 0 && volume != expected) {
            if (leaving) { reset(); return null }
            offset += volume - expected
        }
        if (active) c.volumeAt(kmh).let { if (abs(it - base) >= 0.75f) base = it.roundToInt() }
        val target = (base + offset).coerceIn(1, MAX_VOLUME)
        if (volume == target) { expected = volume; if (leaving) reset(); return null }
        expected = if (volume < target) volume + 1 else volume - 1
        setAt = now
        return expected
    }

    private fun reset() { active = false; leaving = false; offset = 0; expected = -1 }

    private companion object { const val SETTLE_MS = 1_500L; const val HYSTERESIS_KMH = 3 }
}
