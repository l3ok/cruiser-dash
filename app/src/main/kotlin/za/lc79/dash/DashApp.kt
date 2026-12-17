package za.lc79.dash

import android.app.Application

class DashApp : Application() {
    override fun onCreate() {
        super.onCreate()
        za.lc79.dash.util.CrashLog.install(this, BuildConfig.VERSION_CODE)
        val j = za.lc79.dash.util.StartupJournal
        j.note(this, "process started (v${BuildConfig.VERSION_CODE}, pid ${android.os.Process.myPid()}, boot #${j.bootCount(this)})")
        j.note(this, j.describePrevious(j.readHeartbeat(this), System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime(), j.bootCount(this)))
        try {
            val ignoring = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)
            val bucket = if (android.os.Build.VERSION.SDK_INT >= 28) (getSystemService(USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager).appStandbyBucket else -1
            j.note(this, "battery optimisation exempt=$ignoring, standby bucket=$bucket (10 active, 20 working set, 30 frequent, 40 rare, 45 restricted)")
        } catch (_: Exception) { }
        Watchdog.schedule(this)
        // A heartbeat every 10 s: when the next process starts it can say how long after this one the old one disappeared.
        Thread({
            while (true) {
                j.writeHeartbeat(this, DashService.running)
                try { Thread.sleep(10_000) } catch (_: InterruptedException) { return@Thread }
            }
        }, "heartbeat").apply { isDaemon = true }.start()
    }


    /** All data sources live here (not in an Activity), so they keep running when the screen is not showing. */
    val graph: AppGraph by lazy { AppGraph(this) }
}
