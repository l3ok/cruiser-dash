package za.lc79.dash.nav

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import za.lc79.dash.wifi.KeyValues

/**
 * Sends the background recordings (the daily graph recorder files and the automatic trip files) to the Drive log folder.
 * A file is sent when it has grown since it was last sent and has not been written to for two minutes (so the file of the
 * day in progress waits until it is finished); [run] with `force` sends everything now, the day in progress included.
 */
class RecordingUploader(
    private val sources: List<Source>,
    private val planner: NavPlanner,
    private val kv: KeyValues,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val gate = Mutex()   // two overlapping runs (timer + UPLOAD NOW) both saw "not there yet" and created the same file twice

    class Source(val dir: File, val prefix: String, val sub: String)

    companion object {
        const val PART_BYTES = 4_000_000

        /** Splits CSV text at line ends into parts of at most [max] bytes, each starting with the header line. */
        fun split(bytes: ByteArray, max: Int = PART_BYTES): List<ByteArray> {
            if (bytes.size <= max) return listOf(bytes)
            val text = String(bytes, Charsets.UTF_8)
            val lines = text.lines().let { if (it.lastOrNull() == "") it.dropLast(1) else it }      // no phantom empty line after the final newline
            val header = lines.firstOrNull().orEmpty()
            val parts = ArrayList<ByteArray>()
            val sb = StringBuilder(header).append('\n')
            for (l in lines.drop(1)) {
                if (sb.length + l.length + 1 > max - 100 && sb.length > header.length + 1) { parts += sb.toString().toByteArray(); sb.setLength(0); sb.append(header).append('\n') }
                sb.append(l).append('\n')
            }
            if (sb.length > header.length + 1) parts += sb.toString().toByteArray()
            return parts
        }
        fun partName(name: String, i: Int, n: Int) = if (n == 1) name else name.removeSuffix(".csv") + ".part${i + 1}.csv"
    }

    /** Returns a message for the screen. Does nothing (returns "") when it is not allowed to upload. */
    suspend fun run(force: Boolean): String = gate.withLock { runLocked(force) }

    private suspend fun runLocked(force: Boolean): String {
        if (!planner.signedIn() || (!force && !planner.recordingsOn())) return ""
        val now = clock()
        var sent = 0
        var failure: String? = null
        outer@ for (src in sources) {
            val files = src.dir.listFiles { f -> f.name.startsWith(src.prefix) && f.name.endsWith(".csv") }?.sortedBy { it.lastModified() } ?: continue
            for (f in files) {
                val key = "rec:${src.sub}/${f.name}"
                val size = f.length()
                if (size == 0L || kv.get(key) == size.toString()) continue
                if (!force && now - f.lastModified() < 120_000) continue
                if (!force && sent >= 5) break@outer
                val parts = split(f.readBytes())
                for ((i, part) in parts.withIndex()) {
                    val msg = planner.uploadTo(src.sub, partName(f.name, i, parts.size), "text/csv", part, replace = true)
                    if (!msg.startsWith("Uploaded")) { failure = msg; break@outer }
                }
                kv.put(key, size.toString()); sent++
            }
        }
        val stamp = SimpleDateFormat("HH:mm", Locale.US).format(Date(now))
        val msg = when {
            failure != null -> failure
            sent == 0 -> "Recordings are up to date."
            else -> "Uploaded $sent recording file${if (sent == 1) "" else "s"} to Drive."
        }
        planner.setRecStatus("$msg ($stamp)")
        return msg
    }
}
