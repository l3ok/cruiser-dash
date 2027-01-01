package za.lc79.dash

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import za.lc79.dash.util.StartupJournal

/**
 * Persisted periodic job (the system keeps it across reboots by itself, without needing our boot broadcast):
 * if the background service is not running whenever it fires, it starts it again.
 */
class Watchdog : JobService() {
    override fun onStartJob(p: JobParameters?): Boolean {
        if (!DashService.running) {
            StartupJournal.note(this, "watchdog: service was NOT running; starting it")
            try { ContextCompat.startForegroundService(this, Intent(this, DashService::class.java)) }
            catch (e: Exception) { StartupJournal.note(this, "! watchdog could not start the service: ${e.message}") }
            AutoStart.wake(this, "restarted by the watchdog")
        }
        return false
    }

    override fun onStopJob(p: JobParameters?) = false

    companion object {
        private const val ID = 7901
        fun schedule(c: Context) {
            try {
                val js = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                if (js.getPendingJob(ID) != null) return
                val r = js.schedule(
                    JobInfo.Builder(ID, ComponentName(c, Watchdog::class.java)).setPeriodic(15 * 60_000L).setPersisted(true).build(),
                )
                StartupJournal.note(c, "watchdog job scheduled (result=$r)")
            } catch (e: Exception) { StartupJournal.note(c, "! watchdog could not be scheduled: ${e.message}") }
        }
    }
}
