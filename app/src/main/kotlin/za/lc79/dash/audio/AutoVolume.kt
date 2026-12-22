package za.lc79.dash.audio

import kotlin.math.roundToInt

const val MAX_VOLUME = 30

/** How much louder it gets by speed: [minVol] and [maxVol] set the RATIO (not a volume to jump to), 1x at [startKmh] rising evenly to maxVol/minVol x at [maxKmh] and above. */
data class AutoVolumeConfig(val on: Boolean = false, val startKmh: Int = 60, val maxKmh: Int = 120, val minVol: Int = 12, val maxVol: Int = 18) {
    /** Keeps the ranges the right way round whichever of the four values was changed. */
    fun fixed(): AutoVolumeConfig {
        val s = startKmh.coerceIn(5, 175); val v = minVol.coerceIn(1, MAX_VOLUME)
        return copy(startKmh = s, maxKmh = maxKmh.coerceIn(s + 5, 180), minVol = v, maxVol = maxVol.coerceIn(v, MAX_VOLUME))
    }

    /** The multiplier on the driver's own volume at this speed: 1 at [startKmh], maxVol/minVol from [maxKmh]. */
    fun ratioAt(kmh: Int): Float {
        val ratio = maxVol.toFloat() / minVol
        return 1f + (ratio - 1f) * ((kmh - startKmh).toFloat() / (maxKmh - startKmh)).coerceIn(0f, 1f)
    }
}

/**
 * Turns speed into volume steps. Pure logic, so it can be tested. One step per call, so changes fade instead of jumping.
 *
 * [minVol] and [maxVol] are not volumes to jump to: crossing the start speed scales up whatever the driver already has it
 * on, by the ratio those two settings describe, reaching full scale by the max speed. Slowing back down returns it to
 * that original volume. A change by hand while it is scaled is kept as an offset on top until the next time below the
 * start speed.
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
            if (!active) { if (!leaving) offset = 0; active = true; leaving = false; base = volume; expected = -1 }
        } else if (active && kmh < c.startKmh - HYSTERESIS_KMH) { active = false; leaving = true; offset = 0; expected = -1 }

        if (expected >= 0 && volume != expected) {
            if (leaving) { reset(); return null }
            offset += volume - expected
        }
        val target = (if (leaving) base else (base * c.ratioAt(kmh)).roundToInt() + offset).coerceIn(1, MAX_VOLUME)
        if (volume == target) { expected = volume; if (leaving) reset(); return null }
        expected = if (volume < target) volume + 1 else volume - 1
        setAt = now
        return expected
    }

    private fun reset() { active = false; leaving = false; offset = 0; expected = -1 }

    private companion object { const val SETTLE_MS = 1_500L; const val HYSTERESIS_KMH = 3 }
}
