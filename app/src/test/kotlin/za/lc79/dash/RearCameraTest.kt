package za.lc79.dash

import android.app.Application
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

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
        assertEquals(RearCamera.SCREEN, shadowOf(app).nextStartedActivity.component)
    }

    @Test fun saysWhichSettingToUseWhenSwitchedOff() {
        install()
        app.packageManager.setComponentEnabledSetting(RearCamera.SCREEN, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        assertEquals(RearCamera.State.OFF, RearCamera.state(app))
        assertTrue(RearCamera.open(app)!!.contains("Stream media app")); assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun aPrivateScreenIsNotOpened() {
        install(isExported = false)
        assertEquals(RearCamera.State.CLOSED, RearCamera.state(app)); assertTrue(RearCamera.open(app) != null)
    }
}
