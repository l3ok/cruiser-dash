package za.lc79.dash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import za.lc79.dash.util.StartupJournal

/**
 * A second way to get the background service going when BOOT_COMPLETED never reaches the app (some head units block it):
 * Bluetooth connection events are among the few broadcasts Android still delivers to manifest receivers, and the radio's
 * Bluetooth connects to the phone within seconds of waking up. Does nothing when the service is already running.
 */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val acc = i.action == DashService.ACC_ON || i.action == DashService.ACC_OFF
        if (acc) StartupJournal.note(c, "ignition broadcast ${i.action} reached the manifest receiver (service running=${DashService.running})")
        if (i.action == DashService.ACC_OFF) AutoStart.ignitionOff(c)
        if (DashService.running || i.action == DashService.ACC_OFF) return
        StartupJournal.note(c, "service was NOT running; starting it from broadcast ${i.action}")
        try { ContextCompat.startForegroundService(c, Intent(c, DashService::class.java)) }
        catch (e: Exception) { StartupJournal.note(c, "! could not start the service: ${e.message}") }
        AutoStart.wake(c, "restarted by ${i.action}", ignitionOn = i.action == DashService.ACC_ON)
    }
}
