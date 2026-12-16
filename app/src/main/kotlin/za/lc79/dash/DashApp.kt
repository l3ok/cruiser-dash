package za.lc79.dash

import android.app.Application

class DashApp : Application() {
    override fun onCreate() {
        super.onCreate()
        za.lc79.dash.util.CrashLog.install(this, BuildConfig.VERSION_CODE)
        za.lc79.dash.util.StartupJournal.note(this, "process started (v${BuildConfig.VERSION_CODE}, pid ${android.os.Process.myPid()})")
        Watchdog.schedule(this)
    }


    /** All data sources live here (not in an Activity), so they keep running when the screen is not showing. */
    val graph: AppGraph by lazy { AppGraph(this) }
}
