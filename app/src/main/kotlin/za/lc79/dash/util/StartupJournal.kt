package za.lc79.dash.util

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A small text file that survives the process being killed: every process start, boot broadcast, service start/stop and
 * watchdog action is appended with the wall-clock time and the time since the radio booted ("up"). When the dashboard is
 * not connected after a drive, this shows whether the service ever started at boot, and what restarted it.
 */
/** What the previous process wrote last, so the next process can tell "killed" from "radio rebooted". */
data class Heartbeat(val wallMs: Long, val elapsedMs: Long, val bootCount: Int, val serviceRunning: Boolean)

object StartupJournal {
    private const val NAME = "startup-journal.txt"
    private const val MAX_BYTES = 40_000

    fun uptime(): String {
        val s = SystemClock.elapsedRealtime() / 1000
        return "%d:%02d:%02d".format(Locale.US, s / 3600, s / 60 % 60, s % 60)
    }

    @Synchronized
    fun note(c: Context, text: String) {
        try {
            val f = File(c.applicationContext.filesDir, NAME)
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            f.appendText("$stamp up=${uptime()} $text\n")
            if (f.length() > MAX_BYTES) f.writeText(f.readLines().takeLast(250).joinToString("\n", postfix = "\n"))
        } catch (_: Exception) { }
    }

    /** Android's boot counter (-1 if unreadable). Changes only when the radio really reboots. */
    fun bootCount(c: Context): Int = try { android.provider.Settings.Global.getInt(c.contentResolver, "boot_count", -1) } catch (_: Exception) { -1 }

    @Synchronized
    fun writeHeartbeat(c: Context, serviceRunning: Boolean) {
        try {
            File(c.applicationContext.filesDir, "heartbeat")
                .writeText("${System.currentTimeMillis()} ${SystemClock.elapsedRealtime()} ${bootCount(c)} ${if (serviceRunning) 1 else 0}")
        } catch (_: Exception) { }
    }

    @Synchronized
    fun readHeartbeat(c: Context): Heartbeat? = try {
        val p = File(c.applicationContext.filesDir, "heartbeat").takeIf { it.exists() }?.readText()?.trim()?.split(" ")
        if (p == null || p.size < 4) null else Heartbeat(p[0].toLong(), p[1].toLong(), p[2].toInt(), p[3] == "1")
    } catch (_: Exception) { null }

    /** One line saying how the previous process ended: killed (same boot) or the radio rebooted. */
    fun describePrevious(prev: Heartbeat?, nowWallMs: Long, nowElapsedMs: Long, nowBootCount: Int): String {
        if (prev == null) return "no earlier process on record (first run, or data was cleared)"
        val gap = ((nowWallMs - prev.wallMs) / 1000).coerceAtLeast(0)
        val sameBoot = if (prev.bootCount >= 0 && nowBootCount >= 0) prev.bootCount == nowBootCount else nowElapsedMs >= prev.elapsedMs
        val last = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(prev.wallMs))
        val svc = if (prev.serviceRunning) "the service was running" else "the service was not running"
        return if (sameBoot) "previous process was KILLED: last alive $last, ${gap}s before this start, same boot ($svc)"
        else "radio REBOOTED since the previous process: it was last alive $last, ${gap}s before this start ($svc)"
    }

    @Synchronized
    fun lines(c: Context): List<String> = try {
        File(c.applicationContext.filesDir, NAME).takeIf { it.exists() }?.readLines().orEmpty()
    } catch (_: Exception) { emptyList() }

    fun text(c: Context): String = lines(c).let { if (it.isEmpty()) "" else it.joinToString("\n", postfix = "\n") }
}
