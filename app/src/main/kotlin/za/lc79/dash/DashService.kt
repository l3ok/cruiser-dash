package za.lc79.dash

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

/**
 * Foreground service whose only job is to keep the process (and therefore the Bluetooth, OBD, Victron and Wi-Fi
 * loops in [AppGraph]) alive while the dashboard is not on screen. It is sticky, so Android restarts it if killed.
 */
class DashService : Service() {
    private val wakeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) { (application as DashApp).graph.nudge(i.action ?: "wake") }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        za.lc79.dash.util.StartupJournal.note(this, "service created")
        registerReceiver(wakeReceiver, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_DREAMING_STOPPED)
        })
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Cruiser Dash running", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        za.lc79.dash.util.StartupJournal.note(this, "service start command (${if (intent == null) "restarted by Android after being killed" else "started by the app"})")
        startForeground(1, notification())
        KeepAlive.arm(this)
        (application as DashApp).graph.start()
        return START_STICKY
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("Cruiser Dash")
            .setContentText("Reading the car, the battery and Wi-Fi in the background")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running = false
        za.lc79.dash.util.StartupJournal.note(this, "service destroyed")
        try { unregisterReceiver(wakeReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "lc79-running"
        /** True from onCreate to onDestroy of the service in this process. */
        @Volatile var running = false
    }
}
