package za.lc79.dash.data

import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One recorded second of the car and the 2nd battery. */
data class Sample(
    val wallMs: Long, val rpm: Int?, val speed: Int?, val gear: Int?, val load: Int?, val boost: Int?, val coolant: Int?,
    val intake: Int?, val rail: Float?, val rate: Float?, val l100: Float?, val battV: Float?, val battA: Float?, val soc: Float?,
)

/**
 * Always-on, lightweight recorder (about 1 line per second while the engine or battery is reporting). One CSV per day,
 * oldest deleted after [retentionDays]. It lets the graphs be refilled after the app or the radio restarts.
 */
class DataRecorder(
    private val dir: File,
    private val retentionDays: Int = 14,
    private val wall: () -> Long = { System.currentTimeMillis() },
) {
    private var w: BufferedWriter? = null
    private var day = ""
    private var lastWrite = 0L
    private var lastFlush = 0L

    private fun dayOf(t: Long) = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(t))
    private fun file(d: String) = File(dir, "rec-$d.csv")

    @Synchronized
    fun append(e: EngineState?, b: BatteryState?) {
        val now = wall()
        if (now - lastWrite < 1_000) return
        val engineLive = e != null && (e.rpm != null || e.speedKmh != null || e.coolantC != null)
        if (!engineLive && b == null) return
        lastWrite = now
        val d = dayOf(now)
        if (d != day) { w?.let { try { it.flush(); it.close() } catch (_: Exception) {} }; dir.mkdirs(); w = BufferedWriter(FileWriter(file(d), true)); day = d; prune() }
        fun n(v: Any?) = v?.toString() ?: ""
        w?.write(listOf(now, n(e?.rpm), n(e?.speedKmh), n(e?.gear), n(e?.loadPct), n(e?.boostKpa), n(e?.coolantC), n(e?.intakeC),
            n(e?.fuelRailMpa), n(e?.fuelRateLph), n(e?.instL100), n(b?.voltage), n(b?.currentA), n(b?.socPct)).joinToString(",") + "\n")
        if (now - lastFlush >= 5_000) { lastFlush = now; try { w?.flush() } catch (_: Exception) {} }
    }

    @Synchronized fun flush() { try { w?.flush() } catch (_: Exception) {} }

    /** Samples newer than [sinceMs], oldest first. Reads only the tail of the day files, so it is quick. */
    @Synchronized
    fun recent(sinceMs: Long): List<Sample> {
        flush()
        val out = ArrayList<Sample>()
        for (d in listOf(dayOf(sinceMs), dayOf(wall())).distinct()) {
            val f = file(d)
            if (!f.exists()) continue
            for (line in tailLines(f, 96 * 1024)) parse(line)?.takeIf { it.wallMs >= sinceMs }?.let { out += it }
        }
        return out.sortedBy { it.wallMs }
    }

    private fun tailLines(f: File, maxBytes: Int): List<String> = try {
        RandomAccessFile(f, "r").use { r ->
            val len = r.length()
            val start = (len - maxBytes).coerceAtLeast(0)
            r.seek(start)
            val buf = ByteArray((len - start).toInt()); r.readFully(buf)
            val lines = String(buf, Charsets.UTF_8).split('\n')
            if (start > 0) lines.drop(1) else lines                  // first line may be cut in half
        }
    } catch (_: Exception) { emptyList() }

    private fun parse(line: String): Sample? {
        val p = line.split(',')
        if (p.size < 14) return null
        val t = p[0].toLongOrNull() ?: return null
        fun i(k: Int) = p[k].toIntOrNull()
        fun f(k: Int) = p[k].toFloatOrNull()
        return Sample(t, i(1), i(2), i(3), i(4), i(5), i(6), i(7), f(8), f(9), f(10), f(11), f(12), f(13))
    }

    @Synchronized
    fun prune() {
        val cutoff = dayOf(wall() - retentionDays * 86_400_000L)
        dir.listFiles { f -> f.name.startsWith("rec-") && f.name.endsWith(".csv") }?.forEach {
            if (it.name.removePrefix("rec-").removeSuffix(".csv") < cutoff) it.delete()
        }
    }
}
