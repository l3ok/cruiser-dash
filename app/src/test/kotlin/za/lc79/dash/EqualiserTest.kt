package za.lc79.dash

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class EqualiserTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pkg = Equaliser.SCREEN.packageName

    private fun install(isExported: Boolean) = shadowOf(app.packageManager).installPackage(PackageInfo().apply {
        packageName = pkg
        applicationInfo = ApplicationInfo().apply { packageName = pkg; enabled = true }
        activities = arrayOf(ActivityInfo().apply {
            packageName = pkg; name = Equaliser.SCREEN.className; exported = isExported; enabled = true
            applicationInfo = ApplicationInfo().apply { packageName = pkg; enabled = true }
        })
    })

    @Test fun otherRadiosHaveNone() {
        assertFalse(Equaliser.present(app))
        assertTrue(Equaliser.open(app)!!.contains("no equaliser")); assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun opensTheFactoryScreen() {
        install(true)
        assertTrue(Equaliser.present(app)); assertNull(Equaliser.open(app))
        val i = shadowOf(app).nextStartedActivity
        assertEquals("com.tw.eq/.EQActivity", i.component!!.flattenToShortString())
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun usesTheNormalEntryWhenTheScreenIsPrivate() {
        install(false)
        val main = ComponentName(pkg, "$pkg.Main")
        shadowOf(app.packageManager).addActivityIfNotPresent(main)
        shadowOf(app.packageManager).addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        assertNull(Equaliser.open(app))
        assertEquals(main, shadowOf(app).nextStartedActivity.component)
    }

    @Test fun saysSoWhenItCannotBeOpened() {
        install(false)
        assertTrue(Equaliser.open(app)!!.contains("does not let")); assertNull(shadowOf(app).nextStartedActivity)
    }
}
