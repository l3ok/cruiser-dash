package za.lc79.dash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Starts the background service when the radio boots (or the app is updated). Optionally brings the dashboard up. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        za.lc79.dash.util.StartupJournal.note(c, "boot/start broadcast ${i.action} (service running=${DashService.running})")
        ContextCompat.startForegroundService(c, Intent(c, DashService::class.java))
        val graph = (c.applicationContext as DashApp).graph
        graph.wifi.store.reload()
        graph.wifi.log.add("boot/start broadcast: ${i.action}")
        AutoStart.wake(c, "boot broadcast")
    }
}
