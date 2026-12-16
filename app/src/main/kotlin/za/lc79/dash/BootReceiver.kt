package za.lc79.dash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Starts the background service when the radio boots (or the app is updated). Optionally brings the dashboard up. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        za.lc79.dash.util.StartupJournal.note(c, "boot/start broadcast ${i.action} (service running=${DashService.running})")
        ContextCompat.startForegroundService(c, Intent(c, DashService::class.java))
        val graph = (c.applicationContext as DashApp).graph
        graph.wifi.store.reload()
        graph.wifi.log.add("boot/start broadcast: ${i.action}")
        // Android 10+ blocks activities started from the background unless "Display over other apps" is granted.
        if (graph.wifi.store.config.value.showAtBoot && Settings.canDrawOverlays(c)) {
            try {
                c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                graph.wifi.log.add("! could not open the dashboard at boot: ${e.message}")
            }
        }
    }
}
