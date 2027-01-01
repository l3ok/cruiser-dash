package za.lc79.dash

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RearCameraTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun install(isExported: Boolean = true) = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
        packageName = RearCamera.SCREEN.packageName
        applicationInfo = ApplicationInfo().apply { packageName = RearCamera.SCREEN.packageName; enabled = true }
        activities = arrayOf(ActivityInfo().apply {
            packageName = RearCamera.SCREEN.packageName; name = RearCamera.SCREEN.className; exported = isExported; enabled = true
            applicationInfo = ApplicationInfo().apply { packageName = RearCamera.SCREEN.packageName; enabled = true }
        })
    })

    @Test fun otherRadiosHaveNoCameraScreen() {
        assertEquals(RearCamera.State.ABSENT, RearCamera.state(app))
        assertTrue(RearCamera.open(app)!!.contains("no camera screen")); assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun opensTheFactoryCameraScreen() {
        install()
        assertNull(RearCamera.open(app))
        val i = shadowOf(app).nextStartedActivity
        assertEquals("com.tw.reverse/.ReverseActivity", i.component!!.flattenToShortString())
        assertEquals("stays open when not in reverse", 1, i.getIntExtra("iskeypad", 0))
        assertTrue("must not linger for the next real reverse", i.flags and Intent.FLAG_ACTIVITY_NO_HISTORY != 0)
        assertFalse("no overlay without the permission", RearCamera.closeShown)
    }

    @Test fun closeButtonReturnsToTheDashboard() {
        install(); ShadowSettings.setCanDrawOverlays(true)
        assertNull(RearCamera.open(app)); shadowOf(app).nextStartedActivity
        assertTrue(RearCamera.closeShown)
        RearCamera.tapClose()
        assertFalse(RearCamera.closeShown)
        assertEquals(MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
    }

    @Test fun closeButtonGoesWhenTheDashboardIsBack() {
        install(); ShadowSettings.setCanDrawOverlays(true)
        RearCamera.open(app); RearCamera.hideClose(); RearCamera.hideClose()
        assertFalse(RearCamera.closeShown)
    }

    @Test fun saysSoWhenSwitchedOff() {
        install()
        app.packageManager.setComponentEnabledSetting(RearCamera.SCREEN, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        assertEquals(RearCamera.State.OFF, RearCamera.state(app))
        assertTrue(RearCamera.open(app)!!.contains("switched off")); assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun aPrivateScreenIsNotOpened() {
        install(isExported = false)
        assertEquals(RearCamera.State.CLOSED, RearCamera.state(app)); assertTrue(RearCamera.open(app) != null)
    }
}
