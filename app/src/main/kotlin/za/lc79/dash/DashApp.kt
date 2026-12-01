package za.lc79.dash

import android.app.Application

class DashApp : Application() {
    override fun onCreate() {
        super.onCreate()
        za.lc79.dash.util.CrashLog.install(this, BuildConfig.VERSION_CODE)
    }


    /** All data sources live here (not in an Activity), so they keep running when the screen is not showing. */
    val graph: AppGraph by lazy { AppGraph(this) }
}
