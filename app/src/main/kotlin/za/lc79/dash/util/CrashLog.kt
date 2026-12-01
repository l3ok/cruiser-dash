package za.lc79.dash.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CrashSummary(val count: Int = 0, val last: String = "")

/**
 * Keeps the stack trace of every crash (and of every background loop that failed and was restarted) in a small file, so the
 * cause can be read after the fact: Settings > DIAGNOSTICS > EXPORT. Nothing is sent anywhere.
 */
object CrashLog {
    private var file: File? = null
    private var version = 0
    private val _state = MutableStateFlow(CrashSummary())
    val state: StateFlow<CrashSummary> = _state.asStateFlow()
    private const val MAX_BYTES = 60_000

    fun install(ctx: Context, versionCode: Int) {
        file = File(ctx.filesDir, "crash-log.txt")
        version = versionCode
        publish()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            record("CRASH on thread '${t.name}'", e)
            prev?.uncaughtException(t, e)
        }
    }

    @Synchronized
    fun record(what: String, e: Throwable) {
        val f = file ?: return
        try {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            f.appendText("== $stamp  version $version  $what\n${e.stackTraceToString().take(3_500)}\n\n")
            if (f.length() > MAX_BYTES) f.writeText(f.readText().takeLast(MAX_BYTES / 2))
            publish()
        } catch (_: Throwable) {}
    }

    @Synchronized fun text(): String = try { file?.takeIf { it.exists() }?.readText() ?: "" } catch (_: Throwable) { "" }

    @Synchronized fun clear() { try { file?.delete() } catch (_: Throwable) {}; publish() }

    private fun publish() {
        val t = text()
        val entries = t.split("== ").filter { it.isNotBlank() }
        val last = entries.lastOrNull()?.lines()?.take(2)?.joinToString(" ") { it.trim() } ?: ""
        _state.value = CrashSummary(entries.size, last.take(160))
    }
}
