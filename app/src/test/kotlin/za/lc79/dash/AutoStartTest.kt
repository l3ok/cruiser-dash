package za.lc79.dash

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AutoStartTest {
    private val app get() = ApplicationProvider.getApplicationContext<DashApp>()
    private fun skip(s: StartState, now: Long = 1_000_000, boot: Int = 5, on: Boolean = false, enabled: Boolean = true, overlay: Boolean = true) =
        StartRules.skipReason(s, now, boot, on, enabled, overlay)

    @Test fun opensOncePerStart() {
        val shown = StartState(openBoot = 5)
        assertNull("new boot", skip(StartState(openBoot = 4)))
        assertNotNull("killed in the middle of a drive: do not cover Maps", skip(shown))
        assertNull("ignition on always opens", skip(shown, on = true))
        assertNull("revived hours after ignition-off", skip(shown.copy(offAtMs = 100_000, offBoot = 5, pending = true)))
    }

    @Test fun revivalsRightAfterIgnitionOffDoNotOpenIt() {
        val off = StartState(offAtMs = 990_000, offBoot = 5, pending = true, openBoot = 5)
        assertNotNull(skip(off))
        assertNull("the clock restarts at a reboot", skip(off, boot = 6))
        assertNull(skip(off, on = true))
    }

    @Test fun respectsTheSettingAndThePermission() {
        assertTrue(skip(StartState(), enabled = false)!!.contains("OPEN DASHBOARD"))
        assertTrue(skip(StartState(), overlay = false)!!.contains("Display over"))
    }

    private fun home(due: Boolean = false, shown: Boolean = true, starts: Int = 0, own: Boolean = true, fromDash: Boolean = false) =
        StartRules.homeTarget(due, shown, starts, own, fromDash)

    @Test fun homeTargets() {
        assertEquals(HomeTarget.DASHBOARD, home(due = true, own = false))
        assertEquals(HomeTarget.DASHBOARD, home(shown = false, starts = 2))
        assertEquals("crash loop", HomeTarget.LAUNCHER, home(due = true, shown = false, starts = 3))
        assertEquals("Home in another app", HomeTarget.DASHBOARD, home())
        assertEquals("Home on the dashboard", HomeTarget.APPS, home(fromDash = true))
        assertEquals("own launcher chosen", HomeTarget.LAUNCHER, home(own = false))
        assertEquals(listOf(950_000L), StartRules.recent(listOf(100L, 950_000L, 2_000_000L), 1_000_000L))
    }

    @Test fun theHomeActivityIsOffByDefaultAndOpensTheDashboardAtStart() {
        assertFalse(AutoStart.homeEnabled(app))
        AutoStart.setHomeEnabled(app, true)
        assertTrue(AutoStart.homeEnabled(app))
        AutoStart.ignitionOff(app)
        val a = Robolectric.buildActivity(HomeActivity::class.java, Intent(Intent.ACTION_MAIN)).setup().get()
        assertEquals(MainActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
        AutoStart.setHomeEnabled(app, false)
    }

    @Test fun startsFromEarlierBootsAreNotACrashLoop() {
        val sp = app.getSharedPreferences("autostart", 0)
        val now = android.os.SystemClock.elapsedRealtime()
        val boot = za.lc79.dash.util.StartupJournal.bootCount(app)
        sp.edit().putString("starts", "$now,$now,$now").putInt("startsBoot", boot).commit()
        assertEquals(HomeTarget.LAUNCHER, AutoStart.homeTarget(app))
        sp.edit().putInt("startsBoot", boot - 1).commit()
        assertEquals(HomeTarget.DASHBOARD, AutoStart.homeTarget(app))
    }
}
