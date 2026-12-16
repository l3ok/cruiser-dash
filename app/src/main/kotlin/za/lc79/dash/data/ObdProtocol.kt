package za.lc79.dash.data

import kotlin.math.abs

/** Mode 01 PIDs we use. */
object Pid {
    const val STATUS = 0x01        // monitor status: bit 7 = check-engine light, bits 0-6 = stored code count
    const val LOAD = 0x04
    const val COOLANT = 0x05
    const val MAP = 0x0B
    const val RPM = 0x0C
    const val SPEED = 0x0D
    const val MAF = 0x10
    const val INTAKE = 0x0F
    const val THROTTLE_B = 0x47
    const val PEDAL_D = 0x49
    const val PEDAL_E = 0x4A
    const val THROTTLE = 0x11
    const val RAIL = 0x23          // fuel rail gauge pressure, x10 kPa
    const val FUEL_LEVEL = 0x2F
    const val BARO = 0x33
    const val VOLTS = 0x42
    const val FUEL_RATE = 0x5E
    const val RAIL_ABS = 0x59      // fuel rail absolute pressure (diesel), x10 kPa
}

/** Parsing of ELM327 text responses. Pure functions, no I/O. */
object Elm {
    enum class Kind { OK, NO_DATA, UNABLE, CAN_ERROR, UNKNOWN, STOPPED, ERROR, TIMEOUT }

    /** Response text split into non-empty lines, minus the prompt and "SEARCHING...". */
    fun lines(raw: String): List<String> =
        raw.replace(">", "").split('\r', '\n').map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("SEARCHING") }

    fun classify(raw: String): Kind {
        if (!raw.contains('>')) return Kind.TIMEOUT          // never saw the prompt
        val u = lines(raw).joinToString(" ").uppercase()
        return when {
            "UNABLE TO CONNECT" in u || "BUS INIT" in u -> Kind.UNABLE
            "NO DATA" in u -> Kind.NO_DATA
            "CAN ERROR" in u -> Kind.CAN_ERROR
            "STOPPED" in u -> Kind.STOPPED
            u == "?" -> Kind.UNKNOWN
            "ERROR" in u || "BUFFER FULL" in u || "BUS BUSY" in u -> Kind.ERROR
            else -> Kind.OK
        }
    }

    /** Data bytes after "41 <pid>" from the first ECU line that answers. */
    fun pidData(raw: String, pid: Int): ByteArray? {
        val prefix = "41%02X".format(pid)
        for (line in lines(raw)) {
            val hex = line.replace(" ", "").uppercase()
            if (hex.startsWith(prefix) && hex.length > prefix.length) {
                val body = hex.substring(prefix.length).let { if (it.length % 2 == 1) it.dropLast(1) else it }
                if (!body.all { it in '0'..'9' || it in 'A'..'F' }) continue
                return ByteArray(body.length / 2) { body.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            }
        }
        return null
    }

    /**
     * Data after [prefix] (e.g. "6121" for a mode 21 reply to PID 21) as a hex string, or null.
     * Handles single-frame replies and ISO-TP multi-frame replies printed as "0: ..", "1: ..".
     */
    fun positive(raw: String, prefix: String): String? {
        val ls = lines(raw).map { it.replace(" ", "").uppercase() }
        val framed = ls.filter { it.length > 2 && it[1] == ':' && it[0] in '0'..'9' }
        if (framed.isNotEmpty()) {
            val all = framed.joinToString("") { it.substring(2) }
            if (all.startsWith(prefix)) return all.substring(prefix.length)
        }
        for (l in ls) if (l.startsWith(prefix) && l.all { it in '0'..'9' || it in 'A'..'F' }) return l.substring(prefix.length)
        return null
    }

    /** Negative response code from "7F <service> <nrc>", if present. */
    fun negative(raw: String): String? =
        lines(raw).map { it.replace(" ", "").uppercase() }.firstOrNull { it.startsWith("7F") && it.length >= 6 }?.substring(4, 6)

    /** PIDs (base+1..base+32) flagged in a supported-PID bitmap reply. */
    fun supported(base: Int, data: ByteArray): Set<Int> {
        val out = mutableSetOf<Int>()
        for (i in 0 until minOf(4, data.size)) for (bit in 0..7) {
            if ((data[i].toInt() shr (7 - bit)) and 1 == 1) out += base + i * 8 + bit + 1
        }
        return out
    }

    /** Raw PID bytes -> engineering value (see SAE J1979). Null if too short. */
    fun decode(pid: Int, d: ByteArray): Double? {
        fun a() = (d[0].toInt() and 0xFF).toDouble()
        fun ab() = ((d[0].toInt() and 0xFF) * 256 + (d[1].toInt() and 0xFF)).toDouble()
        if (d.isEmpty()) return null
        return when (pid) {
            Pid.RPM -> if (d.size >= 2) ab() / 4.0 else null
            Pid.SPEED, Pid.MAP, Pid.BARO, Pid.STATUS -> a()
            Pid.LOAD, Pid.THROTTLE, Pid.FUEL_LEVEL, Pid.THROTTLE_B, Pid.PEDAL_D, Pid.PEDAL_E -> a() * 100.0 / 255.0
            Pid.MAF -> if (d.size >= 2) ab() / 100.0 else null
            Pid.COOLANT, Pid.INTAKE -> a() - 40.0
            Pid.RAIL, Pid.RAIL_ABS -> if (d.size >= 2) ab() * 0.01 else null   // x10 kPa -> MPa
            Pid.VOLTS -> if (d.size >= 2) ab() / 1000.0 else null
            Pid.FUEL_RATE -> if (d.size >= 2) ab() / 20.0 else null
            else -> null
        }
    }
}

/**
 * Collects the latest value of every PID. Each value expires after its own TTL so a reading the
 * ECU stops answering shows as "--" instead of a stale number. Also integrates trip fuel.
 */
class EngineAccumulator(
    private val tankLitres: Double = 130.0,
    // rpm per km/h in gears 1..5, measured from a real trip (medians of the samples that showed each gear).
    private val gearRatios: List<Double> = listOf(123.2, 64.9, 38.6, 27.7, 23.2),
    private val clock: () -> Long = { 0L },
    private val fuel: FuelTracker? = null,
    /** On-device gear table (calibratable); when set it replaces [gearRatios]. */
    private val gearTable: za.lc79.dash.settings.GearTable? = null,
    private val gearCapture: za.lc79.dash.settings.GearCapture? = null,
    private val meters: TripMeters? = null,
    /** Tyre-size correction learned from GPS; scales displayed speed and distance, never gear detection. */
    private val speedCal: za.lc79.dash.settings.SpeedCal? = null,
) {
    private class V(val v: Double, val at: Long, val ttl: Long)
    private val m = HashMap<Int, V>()
    private var tripL = 0.0
    private var tripKm = 0.0
    private var lastTick = -1L

    fun put(pid: Int, v: Double, now: Long, ttlMs: Long) { m[pid] = V(v, now, ttlMs) }

    private fun get(pid: Int, now: Long): Double? = m[pid]?.takeIf { now - it.at <= it.ttl }?.v

    fun clear() { m.clear(); gear = null; pendingGear = null }

    fun snapshot(now: Long = clock()): EngineState {
        val rawSpeed = get(Pid.SPEED, now)               // as the ECU reports it (factory tyre size)
        speedCal?.noteObd(now, rawSpeed)
        val speed = rawSpeed?.let { it * (speedCal?.factor ?: 1.0) }   // true ground speed: display, distance, L/100
        val rpm = get(Pid.RPM, now)
        gearCapture?.feed(now, rpm, rawSpeed)            // gear ratios are rpm per RAW km/h, independent of tyre size
        // The 1VD does not report fuel rate: estimate it from rpm x load (calibrated by fill-ups) if a tracker exists.
        val rate = get(Pid.FUEL_RATE, now) ?: fuel?.estimate(rpm, get(Pid.LOAD, now))
        if (lastTick >= 0 && rate != null) {
            val dt = (now - lastTick).coerceIn(0, 2_000)
            if (fuel != null) fuel.integrate(rate, speed, dt)
            else if (speed != null) {
                tripL += rate * dt / 3_600_000.0
                tripKm += speed * dt / 3_600_000.0
            }
        }
        if (lastTick >= 0) meters?.integrate(speed, rate, (now - lastTick).coerceIn(0, 2_000))
        lastTick = now

        val map = get(Pid.MAP, now)
        val baro = get(Pid.BARO, now) ?: m[Pid.BARO]?.v ?: 101.0   // baro barely changes: keep last known
        val levelPct = get(Pid.FUEL_LEVEL, now)
        val fi = fuel?.info?.value
        val litres = levelPct?.let { it / 100.0 * tankLitres } ?: fi?.litresLeft
        val pct = levelPct ?: litres?.let { it / (fuel?.tankL ?: tankLitres) * 100.0 }
        val inst = if (rate != null && speed != null && speed >= 8.0) rate / speed * 100.0 else null
        val avg = if (fuel != null) fi?.avgL100 else if (tripKm >= 2.0 && tripL > 0.0) tripL / tripKm * 100.0 else null
        val avgForRange = avg ?: fi?.avg7dL100            // just after an average reset, the 7-day figure keeps the range alive
        val range = if (litres != null && avgForRange != null) litres / avgForRange * 100.0 else null
        val rail = get(Pid.RAIL, now) ?: get(Pid.RAIL_ABS, now)

        return EngineState(
            rpm = rpm?.toInt(),
            speedKmh = speed?.let { Math.round(it).toInt() },
            gear = gearNow(rpm, rawSpeed, now),
            coolantC = get(Pid.COOLANT, now)?.toInt(),
            intakeC = get(Pid.INTAKE, now)?.toInt(),
            loadPct = get(Pid.LOAD, now)?.toInt(),
            throttlePct = get(Pid.THROTTLE, now)?.toInt(),
            boostKpa = map?.let { (it - baro).coerceAtLeast(0.0).toInt() },
            fuelRailMpa = rail?.toFloat(),
            ecuVolts = get(Pid.VOLTS, now)?.toFloat(),
            mafGps = get(Pid.MAF, now)?.toFloat(),
            milOn = get(Pid.STATUS, now)?.toInt()?.let { it and 0x80 != 0 },
            dtcCount = get(Pid.STATUS, now)?.toInt()?.let { it and 0x7F },
            pedalPct = get(Pid.PEDAL_D, now)?.toInt(),
            fuelLitres = litres?.toFloat(),
            fuelLevelPct = pct?.toInt(),
            fuelRateLph = rate?.toFloat(),
            instL100 = inst?.toFloat(),
            avgL100 = avg?.toFloat(),
            rangeKm = range?.toInt(),
        )
    }

    // ---- gear detection: match, debounce, hold --------------------------------------------------------
    private var gear: Int? = null
    private var gearSeenAt = -1L
    private var pendingGear: Int? = null
    private var pendingSince = 0L

    /**
     * Gear from rpm/speed. The rpm and speed readings arrive about a second apart, so while accelerating rpm runs
     * ahead of speed and the ratio reads high; the accepted band is therefore -6% / +15% of each gear's ratio
     * (+8% for 5th, which sits only 19% below 4th). A new gear must persist 0.8 s before it replaces the shown one,
     * and the last gear is held for up to 10 s through clutch-in, shifts and noisy samples.
     */
    private fun gearNow(rpm: Double?, speed: Double?, now: Long): Int? {
        var cand: Int? = null
        val table = gearTable?.ratios?.value ?: gearRatios
        if (rpm != null && speed != null && speed >= 8.0) {
            val r = rpm / speed
            val hits = table.indices.filter { i ->
                val v = table[i]
                // -6% / +15% (+8% for the top gear), but never past the geometric midpoint to a neighbouring gear
                val up = if (i == table.lastIndex) 1.08 else 1.15
                val upLimit = if (i > 0) minOf(v * up, kotlin.math.sqrt(v * table[i - 1])) else v * up
                val lowLimit = if (i + 1 < table.size) maxOf(v * 0.94, kotlin.math.sqrt(v * table[i + 1])) else v * 0.94
                r in lowLimit..upLimit
            }
            if (hits.size == 1) cand = hits[0] + 1
        }
        if (cand != null) {
            if (cand == gear) { gearSeenAt = now; pendingGear = null }
            else {
                if (pendingGear != cand) { pendingGear = cand; pendingSince = now }
                if (gear == null || now - pendingSince >= 800) { gear = cand; gearSeenAt = now; pendingGear = null }
            }
        }
        if (speed != null && speed < 4.0) { gear = null; pendingGear = null; return null }   // stopped: neutral
        return if (gear != null && now - gearSeenAt <= 10_000) gear else null
    }
}
