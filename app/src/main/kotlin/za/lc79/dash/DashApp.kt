package za.lc79.dash

import android.app.Application

class DashApp : Application() {
    /** All data sources live here (not in an Activity), so they keep running when the screen is not showing. */
    val graph: AppGraph by lazy { AppGraph(this) }
}
