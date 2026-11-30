package za.lc79.dash.data

import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One trip meter, like the two on an odometer. Counts only while the engine data is flowing. */
data class TripMeter(
    val startWallMs: Long = 0,
    val km: Double = 0.0,
    val litres: Double = 0.0,
    val movingMs: Long = 0,
    val engineMs: Long = 0,
    val maxKmh: Int = 0,
) {
    /** Average speed while actually moving (stops at lights do not drag it down). */
    val avgKmh: Double? get() = if (movingMs > 60_000 && km > 0.2) km / (movingMs / 3_600_000.0) else null
    val l100: Double? get() = if (km >= 0.3) litres / km * 100.0 else null
}

/**
 * Two independent trip meters (Trip 1 and Trip 2), each with its own reset. They are fed from the same stream as the
 * fuel estimate, in the background service, and saved on the device, so they carry on across stops and restarts.
 */
class TripMeters(
    private val store: KeyValueStore,
    private val clock: () -> Long = { 0L },
    private val wall: () -> Long = { System.currentTimeMillis() },
    val count: Int = 2,
) {
    private val meters = MutableList(count) { load(it) }
    private val _state = MutableStateFlow<List<TripMeter>>(meters.toList())
    val state: StateFlow<List<TripMeter>> = _state.asStateFlow()
    private var lastPublish = 0L
    private var lastSave = 0L

    private fun load(i: Int): TripMeter {
        val p = store.get("m$i")?.split(':') ?: return TripMeter(startWallMs = wall())
        return try {
            TripMeter(p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toLong(), p[4].toLong(), p[5].toInt())
        } catch (_: Exception) { TripMeter(startWallMs = wall()) }
    }

    private fun save(now: Long) {
        meters.forEachIndexed { i, m ->
            store.put("m$i", "${m.startWallMs}:${"%.4f".format(Locale.US, m.km)}:${"%.4f".format(Locale.US, m.litres)}:${m.movingMs}:${m.engineMs}:${m.maxKmh}")
        }
        lastSave = now
    }

    /** [speedKmh]/[rateLph] are null when the ECU is not answering (nothing is counted then). */
    @Synchronized
    fun integrate(speedKmh: Double?, rateLph: Double?, dtMs: Long) {
        if (dtMs <= 0 || (speedKmh == null && rateLph == null)) return
        val d = (speedKmh ?: 0.0) * dtMs / 3_600_000.0
        val l = (rateLph ?: 0.0) * dtMs / 3_600_000.0
        val moving = speedKmh != null && speedKmh >= 3.0
        for (i in meters.indices) {
            val m = meters[i]
            meters[i] = m.copy(
                km = m.km + d, litres = m.litres + l, engineMs = m.engineMs + dtMs,
                movingMs = m.movingMs + if (moving) dtMs else 0, maxKmh = maxOf(m.maxKmh, (speedKmh ?: 0.0).toInt()),
            )
        }
        val now = clock()
        if (now - lastPublish >= 1_000) { lastPublish = now; _state.value = meters.toList() }
        if (now - lastSave >= 15_000) save(now)
    }

    /** Zeroes one meter (0 = Trip 1, 1 = Trip 2); the other is untouched. */
    @Synchronized
    fun reset(index: Int) {
        if (index !in meters.indices) return
        meters[index] = TripMeter(startWallMs = wall())
        save(clock()); _state.value = meters.toList()
    }
}
