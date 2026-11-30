package za.lc79.dash.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

/** One run of the engine (ended by 2 minutes without data). */
data class TripSummary(val startWallMs: Long, val km: Double, val litres: Double) {
    val l100: Double? get() = if (km >= 1.0) litres / km * 100.0 else null
}

data class FuelInfo(
    val k: Double,                  // L/h per (rpm x load%/100); calibrated from fill-ups
    val litresLeft: Double?,        // null until the tank is declared full / level set
    val usedSince: Double,          // estimated litres burnt since the last fill-up
    val kmSince: Double,
    val tankL: Double,
    val avgL100: Double?,           // since last fill-up, once >= 5 km (spans every start since then)
    val message: String,
    val calibrating: Boolean = false,
    val thisTrip: TripSummary? = null,
    val lastTrip: TripSummary? = null,
    val avg7dL100: Double? = null,
    val tripCount: Int = 0,
    val history: List<String> = emptyList(),
)

/**
 * Fuel model for an ECU that reports no fuel rate: L/h = k x rpm x load%/100. The tank level is tracked by
 * integrating that estimate, and k is re-fitted every full-to-full fill-up (litres actually added vs estimated).
 * Everything is saved, so averages carry across starts and across the radio powering off. Engine runs are also
 * kept as trips (a trip ends after 2 minutes without engine data) for "last trip" and 7-day averages.
 */
class FuelTracker(
    private val store: KeyValueStore,
    val tankL: Double = 130.0,
    private val clock: () -> Long = { 0L },
    private val wall: () -> Long = { System.currentTimeMillis() },
) {
    companion object {
        const val DEFAULT_K = 0.0125
        private const val TRIP_GAP_MS = 120_000L
        private const val MAX_TRIPS = 60
    }

    private var k = store.get("k")?.toDoubleOrNull() ?: DEFAULT_K
    private var left: Double? = store.get("left")?.toDoubleOrNull()
    private var used = store.get("used")?.toDoubleOrNull() ?: 0.0
    private var km = store.get("km")?.toDoubleOrNull() ?: 0.0
    private var calibrating = store.get("calibrating") == "1"
    private var message = store.get("msg") ?: "Not calibrated yet. Use FUEL CALIBRATION to start."
    private var history: List<String> = store.get("hist")?.split('|')?.filter { it.isNotBlank() } ?: emptyList()
    private val trips = ArrayList<TripSummary>(parseTrips(store.get("trips")))
    private var curKm = 0.0
    private var curL = 0.0
    private var curStart = 0L
    private var lastIntegrate = -1L
    private var lastSave = 0L
    private var lastPublish = 0L
    private val _info = MutableStateFlow(build())
    val info: StateFlow<FuelInfo> = _info.asStateFlow()

    // a trip that was open when the radio lost power is closed on the next start
    init {
        parseTrips(store.get("cur")).firstOrNull()?.let { if (it.km >= 0.5) trips += it; trimTrips(); store.put("cur", "") }
        _info.value = build()
    }

    private fun parseTrips(s: String?): List<TripSummary> = s?.split(';')?.mapNotNull {
        val p = it.split(':'); if (p.size != 3) null else {
            val a = p[0].toLongOrNull(); val b = p[1].toDoubleOrNull(); val c = p[2].toDoubleOrNull()
            if (a == null || b == null || c == null) null else TripSummary(a, b, c)
        }
    } ?: emptyList()

    private fun fmt(t: TripSummary) = "${t.startWallMs}:${"%.3f".format(Locale.US, t.km)}:${"%.3f".format(Locale.US, t.litres)}"
    private fun trimTrips() { while (trips.size > MAX_TRIPS) trips.removeAt(0) }

    private fun build(): FuelInfo {
        val now = wall()
        val sevenDays = now - 7L * 24 * 3_600_000
        val pool = trips.filter { it.startWallMs >= sevenDays } + listOfNotNull(thisTrip())
        val km7 = pool.sumOf { it.km }
        return FuelInfo(
            k, left, used, km, tankL, if (km >= 5.0) used / km * 100.0 else null, message,
            calibrating = calibrating, thisTrip = thisTrip(), lastTrip = trips.lastOrNull(),
            avg7dL100 = if (km7 >= 5.0) pool.sumOf { it.litres } / km7 * 100.0 else null,
            tripCount = trips.size + (if (thisTrip() != null) 1 else 0), history = history,
        )
    }

    private fun thisTrip(): TripSummary? = if (curStart > 0 && curKm + curL > 0) TripSummary(curStart, curKm, curL) else null

    @Synchronized private fun save(now: Long) {
        store.put("k", k.toString()); store.put("used", used.toString()); store.put("km", km.toString()); store.put("msg", message)
        store.put("calibrating", if (calibrating) "1" else "0"); store.put("hist", history.joinToString("|"))
        store.put("trips", trips.joinToString(";") { fmt(it) })
        store.put("cur", thisTrip()?.let { fmt(it) } ?: "")
        left?.let { store.put("left", it.toString()) }
        lastSave = now
    }

    private fun closeTrip() {
        thisTrip()?.takeIf { it.km >= 0.5 }?.let { trips += it; trimTrips() }
        curStart = 0; curKm = 0.0; curL = 0.0
    }

    fun estimate(rpm: Double?, loadPct: Double?): Double? =
        if (rpm == null || loadPct == null) null else k * rpm * loadPct / 100.0

    @Synchronized
    fun integrate(rateLph: Double, speedKmh: Double?, dtMs: Long) {
        val now = clock()
        if (lastIntegrate >= 0 && now - lastIntegrate > TRIP_GAP_MS) closeTrip()
        lastIntegrate = now
        if (curStart == 0L) curStart = wall()
        val l = rateLph * dtMs / 3_600_000.0
        val d = (speedKmh ?: 0.0) * dtMs / 3_600_000.0
        used += l; km += d; curL += l; curKm += d
        left = left?.let { (it - l).coerceAtLeast(0.0) }
        if (now - lastPublish >= 500) { lastPublish = now; _info.value = build() }
        if (now - lastSave >= 15_000) save(now)
    }

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(wall()))

    // ---- guided calibration ------------------------------------------------------------------------------
    /** Step 1: the tank has just been filled to the brim. Starts counting from zero. */
    @Synchronized
    fun startCalibration() {
        left = tankL; used = 0.0; km = 0.0; calibrating = true
        message = "Calibration started. Drive normally (100 km or more is best), then fill to the brim again."
        save(clock()); _info.value = build()
    }

    @Synchronized
    fun cancelCalibration() {
        calibrating = false; message = "Calibration cancelled."
        save(clock()); _info.value = build()
    }

    /** Step 2: the tank was filled to the brim again with [litres]. Fits the model and starts the next cycle. */
    @Synchronized
    fun finishCalibration(litres: Double): String {
        val m = fillUp(litres)
        calibrating = false
        save(clock()); _info.value = build()
        return m
    }

    /** Scales the model by [factor] (e.g. 1.05 for +5%), for a quick manual trim. */
    @Synchronized
    fun nudge(factor: Double) {
        k = (k * factor).coerceIn(0.003, 0.05)
        message = "Model scaled x${"%.2f".format(factor)} (now ${"%.4f".format(k)})."
        save(clock()); _info.value = build()
    }

    /**
     * Clears the "average since last fill" (distance and fuel counters) but keeps the tank level and the calibration.
     * Not allowed mid-calibration, because the calibration needs those same counters.
     */
    @Synchronized
    fun resetAverage(): String {
        if (calibrating) {
            message = "A calibration is running and needs the average: finish or cancel it first."
        } else {
            used = 0.0; km = 0.0
            message = "Average reset. Tank level and calibration kept; range uses the 7-day average until 5 km are driven."
        }
        save(clock()); _info.value = build()
        return message
    }

    @Synchronized
    fun resetModel() {
        k = DEFAULT_K; message = "Model reset to the default."
        save(clock()); _info.value = build()
    }

    /** The tank was filled to the brim. Only the level changes: the average and calibration counters are left alone (use RESET AVERAGE). */
    @Synchronized
    fun setFull() {
        left = tankL
        message = "Tank set to full (${tankL.toInt()} L). The average was not changed."
        save(clock()); _info.value = build()
    }

    @Synchronized
    fun setLevel(litres: Double) {
        left = litres.coerceIn(0.0, tankL)
        message = "Level set to ${"%.0f".format(left)} L."
        save(clock()); _info.value = build()
    }

    /** Full-to-full fill-up: [litres] added since the last full fill. Re-fits k and resets the counters. */
    @Synchronized
    fun fillUp(litres: Double): String {
        val msg = if (used >= 3.0 && km >= 20.0 && litres > 0.0) {
            val factor = (litres / used).coerceIn(0.5, 2.0)
            k *= factor
            val line = "Calibrated: pump ${"%.1f".format(litres)} L vs estimated ${"%.1f".format(used)} L over ${"%.0f".format(km)} km " +
                "(actual ${"%.1f".format(litres / km * 100)} L/100). Model scaled x${"%.2f".format(factor)}."
            history = (listOf("${stamp()}  x${"%.2f".format(factor)}  ${"%.1f".format(litres)} L vs ${"%.1f".format(used)} L, ${"%.0f".format(km)} km") + history).take(5)
            line
        } else {
            "Fill-up noted, but too little data to calibrate (need >= 20 km and >= 3 L estimated since the last full fill)."
        }
        left = tankL; used = 0.0; km = 0.0; message = msg
        save(clock()); _info.value = build()
        return msg
    }
}

class PrefsStore(private val sp: android.content.SharedPreferences) : KeyValueStore {
    override fun get(key: String): String? = sp.getString(key, null)
    override fun put(key: String, value: String) { sp.edit().putString(key, value).apply() }
}
