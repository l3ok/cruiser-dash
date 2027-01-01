package za.lc79.dash

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import za.lc79.dash.util.StartupJournal

/**
 * A once-a-minute alarm that re-arms itself. Alarms outlive the process, and a non-wakeup alarm that came due while the
 * radio slept is delivered the moment it wakes, so after a sleep the service is back within seconds even if the radio's
 * memory cleaner killed the app and Android did not restart it. Also records how long the radio slept.
 */
object KeepAlive {
    private const val ACTION = "za.lc79.dash.KEEPALIVE"
    const val PERIOD_MS = 60_000L
    /** An alarm this late means the radio was asleep (or the CPU frozen) in between. */
    const val SLEEP_MS = 30_000L

    fun lateMs(dueAt: Long, now: Long): Long = if (dueAt > 0) now - dueAt else 0L

    fun arm(c: Context, afterMs: Long = PERIOD_MS) {
        try {
            val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val at = SystemClock.elapsedRealtime() + afterMs
            val i = Intent(c, KeepAliveReceiver::class.java).setAction(ACTION).putExtra("at", at)
            val pi = PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT)
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, at, pi)   // not a wakeup alarm: it never wakes a sleeping radio itself
        } catch (e: Exception) { StartupJournal.note(c, "! keep-alive alarm could not be set: ${e.message}") }
    }
}

class KeepAliveReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val late = KeepAlive.lateMs(i.getLongExtra("at", 0L), SystemClock.elapsedRealtime())
        val running = DashService.running
        val slept = late > KeepAlive.SLEEP_MS
        if (slept) StartupJournal.note(c, "woke up: keep-alive alarm was ${late / 1000} s late (service running=$running)")
        if (!running) {
            StartupJournal.note(c, "keep-alive: service was NOT running; starting it")
            try { ContextCompat.startForegroundService(c, Intent(c, DashService::class.java)) }
            catch (e: Exception) { StartupJournal.note(c, "! keep-alive could not start the service: ${e.message}") }
        } else if (slept) {
            try { (c.applicationContext as DashApp).graph.nudge("woke from sleep") } catch (_: Exception) { }
        }
        if (!running || slept) AutoStart.wake(c, if (slept) "woke from sleep" else "restarted by the alarm")
        KeepAlive.arm(c)
    }
}
