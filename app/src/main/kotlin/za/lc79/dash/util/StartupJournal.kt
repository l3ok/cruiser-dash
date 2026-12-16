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

    @Synchronized
    fun lines(c: Context): List<String> = try {
        File(c.applicationContext.filesDir, NAME).takeIf { it.exists() }?.readLines().orEmpty()
    } catch (_: Exception) { emptyList() }

    fun text(c: Context): String = lines(c).let { if (it.isEmpty()) "" else it.joinToString("\n", postfix = "\n") }
}
