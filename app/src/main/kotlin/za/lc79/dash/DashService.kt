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

    /** Records ignition, screen and shutdown events so the journal shows what the radio did around each drive. */
    private val journalReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) {
            za.lc79.dash.util.StartupJournal.note(c, "event ${i.action}")
            if (i.action == ACC_OFF) AutoStart.ignitionOff(c)
            if (i.action == ACC_ON) { (application as DashApp).graph.nudge("ignition on"); AutoStart.wake(c, "ignition on", ignitionOn = true) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        za.lc79.dash.util.StartupJournal.note(this, "service created")
        registerReceiver(wakeReceiver, android.content.IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_DREAMING_STOPPED)
        })
        registerReceiver(journalReceiver, android.content.IntentFilter().apply {
            addAction(ACC_ON); addAction(ACC_OFF); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON)
            addAction("android.intent.action.ACTION_SHUTDOWN"); addAction("android.intent.action.QUICKBOOT_POWEROFF")
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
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
        try { unregisterReceiver(journalReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    /** The app was swiped out of the recents list or cleaned: come straight back instead of waiting for the watchdog. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        za.lc79.dash.util.StartupJournal.note(this, "task removed (app swiped away or cleaned); restarting the service in 2 s")
        try {
            val am = getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager
            val pi = PendingIntent.getForegroundService(this, 2, Intent(this, DashService::class.java), PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_UPDATE_CURRENT)
            am.setExactAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + 2_000, pi)
        } catch (e: Exception) { za.lc79.dash.util.StartupJournal.note(this, "! could not schedule the restart: ${e.message}") }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "lc79-running"
        /** Broadcast by this radio's firmware when the ignition (ACC) changes; seen in the factory radio app. */
        const val ACC_ON = "com.unisound.intent.action.ACC_ON"
        const val ACC_OFF = "com.unisound.intent.action.ACC_OFF"
        /** True from onCreate to onDestroy of the service in this process. */
        @Volatile var running = false
    }
}
