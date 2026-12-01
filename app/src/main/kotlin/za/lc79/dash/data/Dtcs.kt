package za.lc79.dash.data

data class Dtc(val code: String, val text: String)

/** Result of the last fault-code read. A list that is null means the ECU did not answer / does not support that service. */
data class DtcState(
    val at: Long = 0,
    val mil: Boolean? = null,          // check-engine light
    val count: Int? = null,            // stored codes counted by the ECU (PID 01)
    val stored: List<Dtc>? = null,     // service 03
    val pending: List<Dtc>? = null,    // service 07
    val permanent: List<Dtc>? = null,  // service 0A
    val busy: Boolean = false,
    val message: String = "",
)

/** A code from a UDS "read DTC" reply (other control units): the code, its failure-type byte and the status byte. */
data class UdsDtc(val code: String, val failureType: Int, val status: Int) {
    val label get() = "$code-%02X".format(failureType)
    /** Status bit 0 = the fault is active now, bit 3 = confirmed. */
    val active get() = status and 0x01 != 0
    val confirmed get() = status and 0x08 != 0
}

/** One control unit that answered the module scan. [dtcs] is null when it does not support being read this way. */
data class ModuleResult(val request: Int, val response: Int, val name: String, val dtcs: List<UdsDtc>?, val note: String)

data class ModuleScan(
    val running: Boolean = false,
    val progress: String = "",
    val modules: List<ModuleResult> = emptyList(),
    val finished: Boolean = false,
)

/** Diagnostic trouble codes: decoding of the replies to services 03 / 07 / 0A, and plain-language names for the common ones. */
object Dtcs {
    /**
     * Codes in a reply to [mode] (0x03 stored, 0x07 pending, 0x0A permanent), or null if the reply is not a positive one.
     * On CAN the first data byte is the number of codes ([canCount]); older buses just list the pairs. Handles ISO-TP
     * multi-frame replies and zero padding.
     */
    fun parse(raw: String, mode: Int, canCount: Boolean): List<String>? {
        val prefix = "%02X".format(mode + 0x40)
        val ls = Elm.lines(raw).map { it.replace(" ", "").uppercase() }
        val payloads = ArrayList<String>()
        val framed = ls.filter { it.length > 2 && it[1] == ':' && it[0] in '0'..'9' }
        if (framed.isNotEmpty()) payloads += framed.joinToString("") { it.substring(2) }
        for (l in ls) if (l.startsWith(prefix) && l.all { it in '0'..'9' || it in 'A'..'F' }) payloads += l
        var found = false
        val out = LinkedHashSet<String>()
        for (p in payloads) {
            if (!p.startsWith(prefix) || !p.all { it in '0'..'9' || it in 'A'..'F' }) continue
            found = true
            val hex = p.substring(2).let { if (it.length % 2 == 1) it.dropLast(1) else it }
            val bytes = hex.chunked(2).map { it.toInt(16) }
            val body = if (canCount && bytes.isNotEmpty()) bytes.drop(1).take(bytes[0] * 2) else bytes
            body.chunked(2).filter { it.size == 2 }.forEach { (a, b) -> if (a != 0 || b != 0) out += code(a, b) }
        }
        return if (found) out.toList() else null
    }

    /** Codes in the data after "59 02" of a UDS reply (availability mask, then 4 bytes per code: 3 code bytes + status). */
    fun parseUds(hexAfterPrefix: String): List<UdsDtc> {
        val h = hexAfterPrefix.filter { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }
        val bytes = h.chunked(2).filter { it.length == 2 }.map { it.toInt(16) }.drop(1)      // first byte: status availability mask
        return bytes.chunked(4).filter { it.size == 4 && !(it[0] == 0 && it[1] == 0 && it[2] == 0) }
            .map { UdsDtc(code(it[0], it[1]), it[2], it[3]) }
    }

    /** Typical Toyota assignments only; anything else is just reported by its address. */
    fun moduleName(request: Int): String = when (request) {
        0x7E0 -> "Engine (typical)"
        0x7E1 -> "Transmission (typical)"
        0x7B0 -> "ABS / skid control (typical)"
        0x7C0 -> "Instrument cluster (typical)"
        else -> "Control unit"
    }

    /** Two bytes -> "P0133": system letter, then three digits (SAE J2012). */
    fun code(a: Int, b: Int): String =
        "${"PCBU"[(a shr 6) and 3]}${(a shr 4) and 3}${(a and 0xF).toString(16).uppercase()}${"%02X".format(b)}"

    fun describe(code: String): String = NAMES[code] ?: when {
        code.startsWith("P1") || code.startsWith("P3") -> "Manufacturer-specific code (look it up in the Toyota service data)"
        code.startsWith("U") -> "Communication fault between control units"
        else -> ""
    }

    private val NAMES = mapOf(
        "P0016" to "Crankshaft / camshaft position correlation",
        "P0087" to "Fuel rail pressure too low",
        "P0088" to "Fuel rail pressure too high",
        "P0089" to "Fuel pressure regulator performance",
        "P0093" to "Fuel system leak (large)",
        "P0100" to "Air flow (MAF) sensor circuit",
        "P0101" to "Air flow (MAF) sensor range / performance",
        "P0102" to "Air flow (MAF) sensor signal low",
        "P0103" to "Air flow (MAF) sensor signal high",
        "P0105" to "Manifold pressure (MAP) sensor circuit",
        "P0106" to "Manifold pressure (MAP) sensor range / performance",
        "P0107" to "Manifold pressure (MAP) sensor signal low",
        "P0108" to "Manifold pressure (MAP) sensor signal high",
        "P0110" to "Intake air temperature sensor circuit",
        "P0112" to "Intake air temperature sensor signal low",
        "P0113" to "Intake air temperature sensor signal high",
        "P0115" to "Coolant temperature sensor circuit",
        "P0116" to "Coolant temperature sensor range / performance",
        "P0117" to "Coolant temperature sensor signal low",
        "P0118" to "Coolant temperature sensor signal high",
        "P0120" to "Throttle / pedal position sensor A circuit",
        "P0121" to "Throttle / pedal position sensor A range / performance",
        "P0122" to "Throttle / pedal position sensor A signal low",
        "P0123" to "Throttle / pedal position sensor A signal high",
        "P0128" to "Coolant thermostat (engine not reaching normal temperature)",
        "P0190" to "Fuel rail pressure sensor circuit",
        "P0191" to "Fuel rail pressure sensor range / performance",
        "P0192" to "Fuel rail pressure sensor signal low",
        "P0193" to "Fuel rail pressure sensor signal high",
        "P0201" to "Injector circuit, cylinder 1", "P0202" to "Injector circuit, cylinder 2",
        "P0203" to "Injector circuit, cylinder 3", "P0204" to "Injector circuit, cylinder 4",
        "P0205" to "Injector circuit, cylinder 5", "P0206" to "Injector circuit, cylinder 6",
        "P0207" to "Injector circuit, cylinder 7", "P0208" to "Injector circuit, cylinder 8",
        "P0217" to "Engine over-temperature",
        "P0234" to "Turbo overboost",
        "P0235" to "Turbo boost sensor A circuit",
        "P0236" to "Turbo boost sensor A range / performance",
        "P0237" to "Turbo boost sensor A signal low",
        "P0238" to "Turbo boost sensor A signal high",
        "P0299" to "Turbo underboost",
        "P0300" to "Random / multiple cylinder misfire",
        "P0301" to "Cylinder 1 misfire", "P0302" to "Cylinder 2 misfire", "P0303" to "Cylinder 3 misfire", "P0304" to "Cylinder 4 misfire",
        "P0305" to "Cylinder 5 misfire", "P0306" to "Cylinder 6 misfire", "P0307" to "Cylinder 7 misfire", "P0308" to "Cylinder 8 misfire",
        "P0335" to "Crankshaft position sensor circuit",
        "P0340" to "Camshaft position sensor circuit",
        "P0380" to "Glow plug / heater circuit",
        "P0401" to "EGR flow insufficient",
        "P0402" to "EGR flow excessive",
        "P0403" to "EGR control circuit",
        "P0404" to "EGR range / performance",
        "P0405" to "EGR sensor signal low",
        "P0406" to "EGR sensor signal high",
        "P0420" to "Catalyst efficiency below threshold",
        "P0480" to "Cooling fan 1 control circuit",
        "P0500" to "Vehicle speed sensor",
        "P0501" to "Vehicle speed sensor range / performance",
        "P0520" to "Engine oil pressure sensor / switch circuit",
        "P0562" to "System voltage low",
        "P0563" to "System voltage high",
        "P0601" to "Control unit memory checksum error",
        "P0606" to "Control unit processor fault",
        "P0641" to "Sensor reference voltage A circuit",
        "P0670" to "Glow plug control module circuit",
        "P0685" to "Engine control relay circuit",
        "P2002" to "Particulate filter (DPF) efficiency below threshold",
        "P2452" to "Particulate filter pressure sensor circuit",
        "P2453" to "Particulate filter pressure sensor range / performance",
        "P2454" to "Particulate filter pressure sensor signal low",
        "P2455" to "Particulate filter pressure sensor signal high",
        "P2459" to "Particulate filter regeneration too frequent",
        "P2463" to "Particulate filter soot accumulation",
        "U0100" to "Lost communication with the engine control unit",
        "U0121" to "Lost communication with the ABS control unit",
        "U0155" to "Lost communication with the instrument cluster",
    )
}
