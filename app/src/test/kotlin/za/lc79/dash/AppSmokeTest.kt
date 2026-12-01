package za.lc79.dash

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Starts the real app (service, graph, main screen) and calls the background code paths, looking for any exception that would crash it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1024dp-h600dp-land-mdpi", sdk = [29])
class AppSmokeTest {
    @Test(timeout = 240_000) fun startupAndBackgroundPathsDoNotThrow() {
        val errors = CopyOnWriteArrayList<Throwable>()
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> errors += e }
        try {
            val app = ApplicationProvider.getApplicationContext<DashApp>()
            fun step(name: String, f: () -> Unit) { try { f() } catch (e: Throwable) { errors += RuntimeException("step '$name' threw", e) } }
            step("service") { Robolectric.buildService(DashService::class.java, Intent(app, DashService::class.java)).create().startCommand(0, 1) }
            step("graph.start") { app.graph.start() }
            step("activity") { Robolectric.buildActivity(MainActivity::class.java).create().start().resume() }   // no frames are drawn: Compose in a paused looper never goes idle
            step("rebind") { app.graph.rebindNavListener(); app.graph.rebindNavListener(force = true) }
            step("planner.tick") { app.graph.planner.tick() }
            step("auth") { app.graph.auth.refresh() }
            step("updater.check") { runBlocking { app.graph.updater.check(manual = false) } }
            step("places.sync") { runBlocking { app.graph.planner.sync() } }
            step("nudge") { app.graph.nudge("test") }
            Thread.sleep(3_000)
        } finally { Thread.setDefaultUncaughtExceptionHandler(prev) }
        assertTrue("crashes found:\n" + errors.joinToString("\n---\n") { it.stackTraceToString().take(1500) }, errors.isEmpty())
    }
}
