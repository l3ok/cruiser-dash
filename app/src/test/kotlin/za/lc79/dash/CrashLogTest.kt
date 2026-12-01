package za.lc79.dash

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import za.lc79.dash.util.CrashLog

@RunWith(RobolectricTestRunner::class)
class CrashLogTest {
    @Test fun recordsStackTracesAndCanBeCleared() {
        CrashLog.install(ApplicationProvider.getApplicationContext(), 99)
        CrashLog.clear()
        assertEquals(0, CrashLog.state.value.count)
        CrashLog.record("background loop 'obd' failed and was restarted", IllegalStateException("boom"))
        CrashLog.record("CRASH on thread 'main'", RuntimeException("again"))
        assertEquals(2, CrashLog.state.value.count)
        assertTrue(CrashLog.text().contains("version 99") && CrashLog.text().contains("IllegalStateException: boom"))
        assertTrue(CrashLog.state.value.last.contains("again"))
        CrashLog.clear()
        assertEquals(0, CrashLog.state.value.count)
    }

    @Test fun staysSmall() {
        CrashLog.install(ApplicationProvider.getApplicationContext(), 1)
        CrashLog.clear()
        repeat(100) { CrashLog.record("x", RuntimeException("e$it")) }
        assertTrue(CrashLog.text().length < 70_000)
    }
}
