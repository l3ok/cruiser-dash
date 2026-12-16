package za.lc79.dash

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import za.lc79.dash.util.StartupJournal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class KeepAliveTest {
    private val app get() = ApplicationProvider.getApplicationContext<DashApp>()

    @Test fun lateMsMeasuresHowLongTheRadioSlept() {
        assertEquals(0L, KeepAlive.lateMs(0L, 5_000L))
        assertEquals(125_000L, KeepAlive.lateMs(1_000_000L, 1_125_000L))
    }

    @Test fun armSchedulesTheAlarmAndTheReceiverRestartsADeadServiceAndRearms() {
        DashService.running = false
        val am = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
        KeepAlive.arm(app, 1_000L)
        assertNotNull(am.nextScheduledAlarm)
        am.scheduledAlarms.clear()

        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(10))
        val past = android.os.SystemClock.elapsedRealtime() - 200_000L          // due 200 s ago: the radio was asleep
        KeepAliveReceiver().onReceive(app, Intent("za.lc79.dash.KEEPALIVE").putExtra("at", past))
        val started = shadowOf(app).nextStartedService
        assertNotNull("service restarted", started)
        assertEquals(DashService::class.java.name, started.component!!.className)
        assertNotNull("alarm re-armed", am.nextScheduledAlarm)
        val journal = StartupJournal.text(app)
        assertTrue(journal, journal.contains("woke up: keep-alive alarm was 200 s late"))
        assertTrue(journal, journal.contains("service was NOT running; starting it"))
    }

    @Test fun aRunningServiceIsLeftAloneAndOnTimeAlarmsAreNotLogged() {
        DashService.running = true
        try {
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(10))
            val before = StartupJournal.lines(app).size
            KeepAliveReceiver().onReceive(app, Intent("za.lc79.dash.KEEPALIVE").putExtra("at", android.os.SystemClock.elapsedRealtime() - 2_000L))
            assertNull(shadowOf(app).nextStartedService)
            assertEquals(before, StartupJournal.lines(app).size)
        } finally { DashService.running = false }
    }
}
