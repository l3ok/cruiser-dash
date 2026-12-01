package za.lc79.dash.data

import java.io.IOException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A line-oriented link to an ELM327. [send] returns everything up to the '>' prompt (or on timeout, whatever arrived). */
interface ElmTransport {
    suspend fun open()
    suspend fun send(cmd: String, timeoutMs: Long): String
    fun close()
}

/**
 * Log of everything sent/received. The first [headSize] lines (adapter setup) are pinned so they are
 * never pushed out; later lines live in a ring. Scan results are kept separately for export.
 */
class ObdLog(
    private val capacity: Int = 1000,
    private val headSize: Int = 100,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val head = ArrayList<String>()
    private val q = ArrayDeque<String>()
    private var dropped = 0
    private val scan = ArrayList<String>()
    private val scans = HashMap<String, Pair<Map<String, String>, String>>()   // mode -> (id -> data, context)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()
    private val _info = MutableStateFlow("")
    val info: StateFlow<String> = _info.asStateFlow()
    private val _victron = MutableStateFlow("")
    val victron: StateFlow<String> = _victron.asStateFlow()
    private val _modules = MutableStateFlow(ModuleScan())
    val modules: StateFlow<ModuleScan> = _modules.asStateFlow()
    fun setModules(s: ModuleScan) { _modules.value = s }
    private val _dtc = MutableStateFlow(DtcState())
    val dtc: StateFlow<DtcState> = _dtc.asStateFlow()
    fun setDtc(s: DtcState) { _dtc.value = s }
    private val _scanStatus = MutableStateFlow("")
    val scanStatus: StateFlow<String> = _scanStatus.asStateFlow()

    @Synchronized
    fun add(line: String) {
        val t = clock()
        val l = "%02d:%02d.%03d %s".format((t / 60_000) % 60, (t / 1000) % 60, t % 1000, line)
        if (head.size < headSize) head.add(l) else {
            q.addLast(l)
            while (q.size > capacity) { q.removeFirst(); dropped++ }
        }
        _version.value = _version.value + 1
    }

    @Synchronized fun addScan(line: String) { scan.add(line); add(line) }

    @Synchronized
    fun lines(): List<String> = head + (if (dropped > 0) listOf("   ... $dropped older lines dropped ...") else emptyList()) + q.toList()

    @Synchronized fun previousScan(mode: String) = scans[mode]
    @Synchronized fun storeScan(mode: String, data: Map<String, String>, context: String) { scans[mode] = data to context }

    fun setInfo(s: String) { _info.value = s }
    fun setVictron(s: String) { _victron.value = s }
    fun setScanStatus(s: String) { _scanStatus.value = s }

    @Synchronized
    fun exportText(): String =
        _info.value + "\n" + _victron.value + "\n\n=== SCAN RESULTS ===\n" + scan.joinToString("\n") + "\n\n=== FULL LOG ===\n" + lines().joinToString("\n")
}

/**
 * Drives one ELM327 connection: hardware setup, ECU probing, and a priority poll loop.
 * Everything is injected so it can be tested with a scripted fake transport.
 *
 * Ignition off is not an error: the dongle stays powered but the ECU is asleep, so probes fail
 * and the link goes to ENGINE_OFF until the ECU answers again.
 */
class ObdSession(
    private val t: ElmTransport,
    private val log: ObdLog,
    private val acc: EngineAccumulator,
    private val clock: () -> Long,
    private val onLink: (LinkState) -> Unit,
    private val onEngine: (EngineState?) -> Unit,
    private val trip: TripSink? = null,
) {
    private var tripOn = false
    private var enhancedOk = false
    private var useSuffix = true
    private var triedAuto = false
    private var supported: Set<Int> = emptySet()
    private var adapterInfo = ""

    /** [trip] items are only polled while trip logging is on; [enhanced] ones are mode 21 ids, which need header 7E0. */
    private class Item(val pid: Int, val intervalMs: Long, val trip: Boolean = false, val enhanced: Boolean = false) {
        var last = -1_000_000L
        var fails = 0
        var disabledUntil = 0L
    }

    private val items = listOf(
        Item(Pid.RPM, 250), Item(Pid.MAP, 250), Item(Pid.SPEED, 500), Item(Pid.LOAD, 600),
        Item(Pid.THROTTLE, 600), Item(Pid.FUEL_RATE, 1000), Item(Pid.COOLANT, 3000),
        Item(Pid.STATUS, 30_000), Item(Pid.INTAKE, 3000), Item(Pid.RAIL, 3000), Item(Pid.RAIL_ABS, 3000),
        Item(Pid.VOLTS, 3000), Item(Pid.FUEL_LEVEL, 30_000), Item(Pid.BARO, 60_000),
        // Trip-logging extras: air flow and pedal for the fuel model, plus the unidentified mode-21 ids that moved with rpm.
        Item(Pid.MAF, 700, trip = true), Item(Pid.PEDAL_D, 1000, trip = true), Item(Pid.PEDAL_E, 1000, trip = true),
        Item(Pid.THROTTLE_B, 3000, trip = true),
        // Mode-21 id AD is nonzero while fuel is being injected and 0 on overrun. The other ids that moved in the
        // scan turned out to be copies of rpm/speed/pedal and only starved the poll loop.
        Item(0xAD, 3000, enhanced = true),
    )
    private val assumed = setOf(
        Pid.RPM, Pid.MAP, Pid.SPEED, Pid.LOAD, Pid.THROTTLE, Pid.COOLANT, Pid.INTAKE, Pid.RAIL, Pid.VOLTS, Pid.BARO,
    )

    private suspend fun ex(cmd: String, timeoutMs: Long = 2_000): String {
        log.add("> $cmd")
        val raw = t.send(cmd, timeoutMs)
        log.add("< " + raw.replace('\r', ' ').replace('\n', ' ').replace(">", "").trim().ifEmpty { "(timeout)" })
        return raw
    }

    private fun pidCmd(pid: Int) = "01%02X".format(pid) + if (useSuffix) "1" else ""

    private suspend fun handleManual(cmd: String, manual: ReceiveChannel<String>) {
        when {
            cmd == "!SCAN21" -> scan(0x21, (0x00..0xFF).toList(), manual)
            cmd == "!SCAN22" -> scan(0x22, (0x0000..0x01FF).toList(), manual)
            cmd == "!SCANF4" -> scan(0x22, (0xF400..0xF5FF).toList(), manual, "22F4")   // WWH-OBD (ISO 27145-2) data identifiers
            cmd == "!SNIFF" -> sniff(manual)
            cmd == "!STOP" -> {}
            cmd == "!DTC" -> readDtcs()
            cmd == "!CLEARDTC" -> clearDtcs()
            cmd == "!MODULES" -> scanModules(manual)
            cmd == "!TRIP1" -> tripStart()
            cmd == "!TRIP0" -> tripStop()
            else -> ex(cmd, 4_000)
        }
    }

    /**
     * Read-only sweep of an enhanced mode (21 or 22) against the engine ECU (7E0). Records every positive
     * reply, and diffs against the previous sweep of the same mode so values that change with rpm/load stand out.
     */
    private suspend fun scan(mode: Int, ids: List<Int>, manual: ReceiveChannel<String>, tag: String? = null) {
        val name = tag ?: "%02X".format(mode)
        val svc = "%02X".format(mode)
        val width = if (mode == 0x22) 4 else 2
        val e = acc.snapshot(clock())
        val ctx = "rpm=${e.rpm} speed=${e.speedKmh} load=${e.loadPct}% throttle=${e.throttlePct}% coolant=${e.coolantC} boost=${e.boostKpa}"
        log.addScan("=== SCAN $name START: $ctx ===")
        val sh = ex("ATSH7E0", 1_500)
        if (Elm.classify(sh) != Elm.Kind.OK) {
            log.addScan("! ATSH7E0 refused by the dongle ('${sh.trim()}'): scan aborted")
            log.setScanStatus("Scan $name aborted: dongle refused ATSH7E0")
            ex("ATSH7DF", 1_500); return
        }
        val hits = LinkedHashMap<String, String>()
        val nrcs = HashMap<String, Int>()
        var noData = 0; var bad = 0; var timeouts = 0; var stopped = false
        for ((n, id) in ids.withIndex()) {
            if (manual.tryReceive().getOrNull() == "!STOP") { stopped = true; break }
            val idHex = "%0${width}X".format(id)
            val raw = t.send("$svc$idHex", 1_500)
            val k = Elm.classify(raw)
            val data = if (k == Elm.Kind.OK) Elm.positive(raw, "${"%02X".format(mode + 0x40)}$idHex") else null
            when {
                data != null -> { hits[idHex] = data; log.addScan("HIT $name $idHex -> $data") }
                k == Elm.Kind.TIMEOUT -> { timeouts++; if (timeouts >= 5) throw IOException("dongle stopped responding during scan") }
                k == Elm.Kind.NO_DATA -> noData++
                else -> { bad++; Elm.negative(raw)?.let { nrcs.merge(it, 1, Int::plus) } }
            }
            if (n % 8 == 0) log.setScanStatus("Scan $name: ${n + 1}/${ids.size}  hits=${hits.size}  (dashboard paused)")
            yield()
        }
        ex(if (tripOn && enhancedOk) "ATSH7E0" else "ATSH7DF", 1_500)
        log.addScan("=== SCAN $name ${if (stopped) "STOPPED" else "DONE"}: ${hits.size} hits, $noData no-data, $bad other, NRCs=$nrcs ===")

        val prev = log.previousScan(name)
        if (prev != null && !stopped) {
            log.addScan("--- DIFF $name: before (${prev.second}) -> now ($ctx) ---")
            var changed = 0
            for (id in (prev.first.keys + hits.keys).toSortedSet()) {
                val a = prev.first[id]; val b = hits[id]
                if (a != b) { changed++; log.addScan("DIFF $name $id: ${a ?: "(none)"} -> ${b ?: "(none)"}") }
            }
            log.addScan("--- $changed ids changed ---")
        }
        if (!stopped) log.storeScan(name, hits, ctx)
        log.setScanStatus("Scan $name ${if (stopped) "stopped" else "done"}: ${hits.size} hits. Run it again at different rpm to get a DIFF.")
    }

    // ---------------------------------------------------------------- CAN sniff (listen-only)
    private class ByteStat { var min = 255; var max = 0; var sum = 0L; var n = 0
        val mean get() = if (n == 0) 0.0 else sum.toDouble() / n
        fun add(v: Int) { if (v < min) min = v; if (v > max) max = v; sum += v; n++ } }
    private class IdStat { var frames = 0; var len = 0; val b = Array(8) { ByteStat() } }

    private fun parseFrames(raw: String, into: MutableMap<String, IdStat>): Int {
        var n = 0
        for (line in raw.split('\r', '\n')) {
            val tok = line.trim().split(' ').filter { it.isNotEmpty() }
            if (tok.size < 2 || tok[0].length != 3 || tok.size > 9) continue
            if (!tok.all { it.all { c -> c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f' } }) continue
            if (tok.drop(1).any { it.length != 2 }) continue
            val st = into.getOrPut(tok[0].uppercase()) { IdStat() }
            st.frames++; n++
            st.len = maxOf(st.len, tok.size - 1)
            for (i in 1 until tok.size) st.b[i - 1].add(tok[i].toInt(16))
        }
        return n
    }

    private var prevSniff: Pair<Map<String, IdStat>, String>? = null

    /**
     * Passive look at the CAN bus through the OBD port (ATMA sends nothing). Samples in short bursts, because the
     * dongle's serial link cannot keep up with a busy bus. Run it at steady idle, then at a steady 2,500 rpm, and the
     * second run prints which ids/bytes changed, plus any 16-bit field that looks like engine rpm.
     */
    private suspend fun sniff(manual: ReceiveChannel<String>) {
        val e = acc.snapshot(clock())
        val rpm = e.rpm
        val ctx = "rpm=${e.rpm} speed=${e.speedKmh} load=${e.loadPct}% pedal=${e.pedalPct}%"
        log.addScan("=== SNIFF START: $ctx ===")
        for (c in listOf("ATH1", "ATCAF0")) ex(c, 1_500)
        val stats = LinkedHashMap<String, IdStat>()
        var frames = 0; var rounds = 0; var overflow = 0; var stopped = false
        val rounds0 = 6
        for (r in 1..rounds0) {
            if (manual.tryReceive().getOrNull() == "!STOP") { stopped = true; break }
            log.setScanStatus("CAN sniff: burst $r/$rounds0, ${stats.size} ids, $frames frames (dashboard paused)")
            val raw = t.send("ATMA", 2_500)
            val stop = t.send("", 1_500)                          // any character ends monitoring
            if (raw.contains("BUFFER FULL") || stop.contains("BUFFER FULL")) overflow++
            frames += parseFrames(raw + "\n" + stop, stats)
            rounds++
            yield()
        }
        for (c in listOf("ATH0", "ATCAF1")) ex(c, 1_500)
        val secs = rounds * 2.5
        if (stats.isEmpty()) {
            log.addScan("! SNIFF: no frames seen. The OBD port may be behind a gateway that hides the engine bus, or the dongle does not support ATMA.")
            log.setScanStatus("CAN sniff: no frames seen")
            return
        }
        log.addScan("--- SNIFF: ${stats.size} ids, $frames frames in $rounds bursts (~${"%.0f".format(frames / secs)}/s), buffer-full bursts=$overflow ---")
        for ((id, st) in stats.toSortedMap()) {
            val bytes = (0 until st.len).joinToString(" ") { "%02X-%02X".format(st.b[it].min, st.b[it].max) }
            log.addScan("ID $id n=${st.frames} len=${st.len}: $bytes")
        }
        // 16-bit fields that look like rpm (or rpm x4), using the rpm polled just before the sniff
        if (rpm != null && rpm > 300) {
            for ((id, st) in stats.toSortedMap()) for (i in 0 until st.len - 1) {
                val w = st.b[i].mean * 256 + st.b[i + 1].mean
                for ((name, target) in listOf("rpm" to rpm.toDouble(), "rpm x4" to rpm * 4.0)) {
                    if (kotlin.math.abs(w - target) <= 0.04 * target && st.b[i].max - st.b[i].min <= 4) {
                        log.addScan("RPM-LIKE: ID $id bytes $i-${i + 1} ~ ${"%.0f".format(w)} (matches $name $rpm)")
                    }
                }
            }
        }
        val prev = prevSniff
        if (prev != null && !stopped) {
            log.addScan("--- SNIFF DIFF: before (${prev.second}) -> now ($ctx) ---")
            var n = 0
            for (id in (prev.first.keys + stats.keys).toSortedSet()) {
                val a = prev.first[id]; val b = stats[id]
                if (a == null || b == null) { n++; log.addScan("DIFF ID $id: ${if (a == null) "appeared" else "disappeared"}"); continue }
                for (i in 0 until minOf(a.len, b.len)) {
                    val x = a.b[i]; val y = b.b[i]
                    val apart = x.max < y.min || y.max < x.min
                    if (apart && kotlin.math.abs(x.mean - y.mean) >= 4) {
                        n++; log.addScan("DIFF ID $id byte $i: %02X-%02X (mean %.0f) -> %02X-%02X (mean %.0f)".format(x.min, x.max, x.mean, y.min, y.max, y.mean))
                    }
                }
            }
            log.addScan("--- $n byte changes ---")
        }
        if (!stopped) prevSniff = stats to ctx
        log.setScanStatus("CAN sniff done: ${stats.size} ids. Run again at a different rpm to get a DIFF.")
    }

    // ------------------------------------------------------------------------------------ fault codes
    private suspend fun readMode(mode: Int, canCount: Boolean): List<Dtc>? {
        val raw = ex("%02X".format(mode), 6_000)
        return when (Elm.classify(raw)) {
            Elm.Kind.NO_DATA -> emptyList()      // ECUs answer NO DATA when they have nothing to report
            Elm.Kind.OK -> Dtcs.parse(raw, mode, canCount)?.map { Dtc(it, Dtcs.describe(it)) }
            else -> null
        }
    }

    /** Reads the check-engine status and the stored (03), pending (07) and permanent (0A) fault codes. Read-only. */
    private suspend fun readDtcs() {
        log.setDtc(log.dtc.value.copy(busy = true, message = "Reading…"))
        val proto = Elm.lines(ex("ATDPN", 1_500)).firstOrNull()?.removePrefix("A") ?: "6"
        val canCount = proto in setOf("6", "7", "8", "9", "A", "B", "C")
        val status = Elm.pidData(ex(pidCmd(Pid.STATUS), 3_000), Pid.STATUS)?.firstOrNull()?.toInt()?.and(0xFF)
        val stored = readMode(0x03, canCount)
        val pending = readMode(0x07, canCount)
        val permanent = readMode(0x0A, canCount)
        val answered = status != null || stored != null
        log.setDtc(
            DtcState(
                at = System.currentTimeMillis(), mil = status?.let { it and 0x80 != 0 }, count = status?.and(0x7F),
                stored = stored, pending = pending, permanent = permanent,
                message = if (answered) "" else "No answer from the ECU. Turn the ignition on and read again.",
            ),
        )
        log.add("fault codes: stored=${stored?.joinToString { it.code } ?: "n/a"} pending=${pending?.joinToString { it.code } ?: "n/a"} permanent=${permanent?.joinToString { it.code } ?: "n/a"} mil=${status?.let { it and 0x80 != 0 }}")
    }

    /** Service 04: erases the stored codes and freeze-frame data (engine ECU only). Allowed while moving; the screen asks for two taps. */
    private suspend fun clearDtcs() {
        log.setDtc(log.dtc.value.copy(busy = true, message = "Clearing…"))
        val raw = ex("04", 6_000)
        val ok = Elm.lines(raw).any { it.replace(" ", "").uppercase().startsWith("44") }
        log.add(if (ok) "fault codes cleared" else "! the ECU did not accept the clear request: ${Elm.lines(raw).joinToString(" ")}")
        readDtcs()
        log.setDtc(log.dtc.value.copy(message = if (ok) "Codes cleared. Permanent codes stay until the fault is really fixed." else "The ECU did not accept the clear request."))
    }

    /**
     * Read-only scan of the other control units on the CAN bus. For each possible request address (0x700..0x7F7, response =
     * request + 8) it sends TesterPresent (3E 00); a unit that answers is then asked for its codes with UDS ReadDTCInformation
     * (19 02 FF). Nothing is written, no diagnostic session is opened, nothing is cleared.
     */
    private suspend fun scanModules(manual: ReceiveChannel<String>) {
        val ids = (0x700..0x7F7).filter { it and 0x8 == 0 }
        val found = ArrayList<ModuleResult>()
        log.setModules(ModuleScan(running = true, progress = "Starting…"))
        log.addScan("=== MODULE SCAN START (${ids.size} addresses, read-only) ===")
        var stopped = false
        for ((n, id) in ids.withIndex()) {
            if (manual.tryReceive().getOrNull() == "!STOP") { stopped = true; break }
            if (n % 4 == 0) log.setModules(ModuleScan(running = true, progress = "Checking %03X (%d of %d), found %d".format(id, n + 1, ids.size, found.size), modules = found.toList()))
            val hex = "%03X".format(id)
            if (Elm.classify(ex("ATSH$hex", 1_000)) != Elm.Kind.OK) continue
            val r = ex("3E00", 700)
            val answered = Elm.classify(r) == Elm.Kind.OK &&
                Elm.lines(r).map { it.replace(" ", "").uppercase() }.any { it.startsWith("7E") || it.startsWith("7F") }
            if (!answered) continue
            val d = ex("1902FF", 4_000)
            val data = if (Elm.classify(d) == Elm.Kind.OK) Elm.positive(d, "5902") else null
            val nrc = Elm.negative(d)
            val res = when {
                data != null -> ModuleResult(id, id + 8, Dtcs.moduleName(id), Dtcs.parseUds(data), "")
                nrc != null -> ModuleResult(id, id + 8, Dtcs.moduleName(id), null, "answers, but cannot be read this way (code $nrc)")
                else -> ModuleResult(id, id + 8, Dtcs.moduleName(id), null, "answers, no readable fault list")
            }
            found += res
            log.addScan("MODULE %03X -> %03X: %s".format(id, id + 8, res.dtcs?.joinToString { it.label + "/" + "%02X".format(it.status) }?.ifEmpty { "no codes" } ?: res.note))
        }
        ex(if (tripOn && enhancedOk) "ATSH7E0" else "ATSH7DF", 1_500)       // restore the normal request address
        log.addScan("=== MODULE SCAN DONE: ${found.size} modules${if (stopped) " (stopped)" else ""} ===")
        log.setModules(ModuleScan(running = false, progress = if (stopped) "Stopped" else "Done", modules = found.toList(), finished = true))
    }

    private suspend fun hardwareInit() {
        val z = ex("ATZ", 3_000)
        adapterInfo = Elm.lines(z).lastOrNull() ?: ""
        for (c in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP6")) ex(c, 1_500)
        val id = ex("ATI", 1_500)
        adapterInfo = Elm.lines(id).firstOrNull() ?: adapterInfo
        val proto = Elm.lines(ex("ATDPN", 1_500)).firstOrNull() ?: "?"
        val volts = Elm.lines(ex("ATRV", 1_500)).firstOrNull() ?: "?"
        adapterInfo = "$adapterInfo, protocol $proto, adapter voltage $volts"
        publishInfo()
    }

    private fun publishInfo() {
        val sup = if (supported.isEmpty()) "unknown" else supported.sorted().joinToString(" ") { "%02X".format(it) }
        log.setInfo("Adapter: $adapterInfo | suffix: $useSuffix | supported PIDs: $sup")
    }

    /** True if an ECU answered 0100 (and records which PIDs it supports). */
    private suspend fun probe(): Boolean {
        if (tryProbe()) return true
        if (!triedAuto) { triedAuto = true; ex("ATSP0", 1_500); return tryProbe() }
        return false
    }

    private suspend fun tryProbe(): Boolean {
        val raw = ex("0100", 8_000)
        if (Elm.classify(raw) != Elm.Kind.OK) return false
        val d = Elm.pidData(raw, 0x00) ?: return false
        val sup = Elm.supported(0x00, d).toMutableSet()
        for (base in listOf(0x20, 0x40)) {
            if (base !in sup) break
            val r = ex("01%02X".format(base), 4_000)
            val dd = Elm.pidData(r, base) ?: break
            sup += Elm.supported(base, dd)
        }
        supported = sup
        publishInfo()
        return true
    }

    suspend fun run(manual: ReceiveChannel<String>) {
        onLink(LinkState.CONNECTING)
        hardwareInit()
        while (true) {
            if (!probe()) {
                onLink(LinkState.ENGINE_OFF)
                onEngine(null)
                acc.clear()
                waitDraining(manual, 5_000)
                continue
            }
            onLink(LinkState.CONNECTING)
            pollUntilEcuGone(manual)
            onLink(LinkState.ENGINE_OFF)
            onEngine(null)
            acc.clear()
            // Never go straight back to probing: an ECU that answers 0100 but nothing else would otherwise be hammered in a tight loop.
            waitDraining(manual, 2_000)
        }
    }

    private suspend fun waitDraining(manual: ReceiveChannel<String>, ms: Long) {
        val end = clock() + ms
        while (clock() < end) {
            manual.tryReceive().getOrNull()?.let { handleManual(it, manual) }
            delay(100)
        }
    }

    private fun active(i: Item, now: Long): Boolean {
        if (now < i.disabledUntil) return false
        if (i.enhanced) return tripOn && enhancedOk
        if (i.trip && !tripOn) return false
        return i.pid in (if (supported.isEmpty()) assumed else supported)
    }

    private fun cmdFor(i: Item) = if (i.enhanced) "21%02X".format(i.pid) else pidCmd(i.pid)

    private fun ByteArray.hex() = joinToString("") { "%02X".format(it) }

    private suspend fun tripStart() {
        val r = ex("ATSH7E0", 1_500)
        enhancedOk = Elm.classify(r) == Elm.Kind.OK
        tripOn = true
        items.filter { it.trip || it.enhanced }.forEach { it.fails = 0; it.disabledUntil = 0; it.last = -1_000_000L }
        log.add(if (enhancedOk) "trip logging ON (engine ECU 7E0, enhanced ids enabled)" else "! trip logging ON, enhanced ids unavailable (ATSH7E0 refused)")
    }

    private suspend fun tripStop() {
        tripOn = false
        if (enhancedOk) ex("ATSH7DF", 1_500)
        enhancedOk = false
        log.add("trip logging OFF")
    }

    private suspend fun pollUntilEcuGone(manual: ReceiveChannel<String>) {
        var consecutiveFail = 0
        var timeouts = 0
        var live = false
        items.forEach { it.fails = 0; it.disabledUntil = 0; it.last = -1_000_000L }
        while (true) {
            val cmd = manual.tryReceive().getOrNull()
            if (cmd != null) { handleManual(cmd, manual); continue }

            val now = clock()
            val item = items.filter { active(it, now) && now - it.last >= it.intervalMs }
                .maxByOrNull { (now - it.last).toDouble() / it.intervalMs }
            if (item == null) { onEngine(acc.snapshot(now)); delay(25); continue }
            item.last = now

            val raw = ex(cmdFor(item))
            val kind = Elm.classify(raw)
            var value: Double? = null
            var hex: String? = null
            if (kind == Elm.Kind.OK) {
                if (item.enhanced) hex = Elm.positive(raw, "61%02X".format(item.pid))
                else Elm.pidData(raw, item.pid)?.let { d -> hex = d.hex(); value = Elm.decode(item.pid, d) }
            }
            val ok = if (item.enhanced) hex != null else value != null
            if (ok) {
                value?.let { acc.put(item.pid, it, clock(), item.intervalMs * 4 + 2_500) }
                if (tripOn) trip?.row(clock(), (if (item.enhanced) "21-" else "01-") + "%02X".format(item.pid), hex ?: "", value)
                item.fails = 0
                if (!item.enhanced) { consecutiveFail = 0; timeouts = 0 }
                if (!live && !item.enhanced) { live = true; onLink(LinkState.LIVE) }
            } else {
                if (kind == Elm.Kind.UNKNOWN && useSuffix && !item.enhanced) {
                    useSuffix = false
                    log.add("! '?' to suffixed request: disabling response-count suffix")
                    publishInfo()
                    item.last = -1_000_000L
                    continue
                }
                item.fails++
                if (kind == Elm.Kind.TIMEOUT) timeouts++
                if (!item.enhanced) consecutiveFail++            // an unsupported enhanced id says nothing about the ECU
                if (item.fails >= 3 && live) {
                    item.disabledUntil = now + 300_000
                    log.add("! ${if (item.enhanced) "21" else "01"}-%02X not answering, pausing it for 5 min".format(item.pid))
                }
                if (timeouts >= 3) throw IOException("OBD dongle stopped responding")
                // Physical addressing of the engine ECU should work for mode 01 too; if not, fall back to broadcast.
                if (tripOn && enhancedOk && consecutiveFail >= 4) {
                    ex("ATSH7DF", 1_500)
                    enhancedOk = false
                    log.add("! mode 01 failed on 7E0: back to broadcast address, enhanced ids disabled")
                    consecutiveFail = 0
                }
                if (consecutiveFail >= 8) return
            }
            onEngine(acc.snapshot(clock()))
        }
    }
}
