package za.lc79.dash.data

import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TripStatus(val on: Boolean = false, val rows: Int = 0, val elapsedMs: Long = 0, val file: String = "")

/** Receives every decoded sample while a trip is being recorded. */
interface TripSink {
    fun row(tMs: Long, id: String, hex: String, value: Double?)
}

/**
 * Long-format CSV for offline analysis (fuel model fitting, gear detection):
 *   t_ms,id,hex,value,extra      id = 01-<pid> (standard), 21-<id> (enhanced) or SNAP (1 Hz summary)
 * Written incrementally and flushed every ~2 s, so an abrupt power-off loses at most a couple of seconds.
 */
class TripLogger(
    private val dir: File,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val wall: () -> Long = { System.currentTimeMillis() },
) : TripSink {
    private var w: BufferedWriter? = null
    private var t0 = 0L
    private var rows = 0
    private var lastFlush = 0L
    private var lastSnap = -10_000L
    private var fileName = ""
    private val _status = MutableStateFlow(TripStatus())
    val status: StateFlow<TripStatus> = _status.asStateFlow()

    @Synchronized
    fun start(header: String = "") {
        if (w != null) return                                   // already recording (e.g. after a reconnect)
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(wall()))
        val f = File(dir, "trip-$stamp.csv")
        fileName = f.name
        w = BufferedWriter(FileWriter(f)).also {
            it.write("# cruiser-dash trip log started $stamp $header\n")
            it.write("t_ms,id,hex,value,extra\n")
        }
        t0 = clock(); rows = 0; lastFlush = t0; lastSnap = -10_000L
        publish(true)
    }

    @Synchronized
    fun stop() {
        w?.let { try { it.flush(); it.close() } catch (_: Exception) {} }
        w = null
        publish(false)
    }

    @Synchronized
    override fun row(tMs: Long, id: String, hex: String, value: Double?) {
        val out = w ?: return
        out.write("${tMs - t0},$id,$hex,${value?.let { "%.3f".format(Locale.US, it) } ?: ""},\n")
        rows++
        maybeFlush(tMs, out)
    }

    /** One summary row per second: engine state plus the fuel estimate. */
    @Synchronized
    fun snap(e: EngineState?, fuel: FuelInfo?) {
        val out = w ?: return
        e ?: return
        val now = clock()
        if (now - lastSnap < 1_000) return
        lastSnap = now
        val ratio = if (e.rpm != null && (e.speedKmh ?: 0) >= 5) "%.2f".format(Locale.US, e.rpm / e.speedKmh!!.toDouble()) else ""
        val extra = "rpm=${e.rpm ?: ""};spd=${e.speedKmh ?: ""};ratio=$ratio;gear=${e.gear ?: ""};load=${e.loadPct ?: ""};" +
            "maf=${e.mafGps ?: ""};pedal=${e.pedalPct ?: ""};boost=${e.boostKpa ?: ""};usedL=${fuel?.let { "%.3f".format(Locale.US, it.usedSince) } ?: ""}"
        out.write("${now - t0},SNAP,,${e.fuelRateLph?.let { "%.3f".format(Locale.US, it.toDouble()) } ?: ""},$extra\n")
        rows++
        maybeFlush(now, out)
    }

    private fun maybeFlush(now: Long, out: BufferedWriter) {
        if (now - lastFlush >= 2_000) {
            lastFlush = now
            try { out.flush() } catch (_: Exception) {}
            publish(true)
        }
    }

    private fun publish(on: Boolean) {
        _status.value = TripStatus(on, rows, if (on) clock() - t0 else _status.value.elapsedMs, fileName)
    }

    /** Keeps the newest [keep] trip files (and never more than [maxBytes] in total); the current file is never deleted. */
    @Synchronized
    fun prune(keep: Int = 20, maxBytes: Long = 60L * 1024 * 1024) {
        val files = dir.listFiles { f -> f.name.startsWith("trip-") && f.name.endsWith(".csv") }?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        files.forEachIndexed { i, f ->
            total += f.length()
            if ((i >= keep || total > maxBytes) && f.name != fileName) f.delete()
        }
    }

    fun latestFile(): File? = dir.listFiles { f -> f.name.startsWith("trip-") && f.name.endsWith(".csv") }?.maxByOrNull { it.lastModified() }
}
