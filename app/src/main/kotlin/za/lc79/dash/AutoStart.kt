package za.lc79.dash

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import za.lc79.dash.util.StartupJournal

/** What is remembered between processes about the last ignition-off and the last time the dashboard was shown. */
data class StartState(val offAtMs: Long = 0, val offBoot: Int = -2, val pending: Boolean = false, val openBoot: Int = -2)

enum class HomeTarget { DASHBOARD, APPS, LAUNCHER }

/** The decisions, kept free of Android so they can be tested. Times are elapsedRealtime (they include sleep). */
object StartRules {
    /** The firmware kills the app once or twice in the seconds after ignition-off; restarts in that window are not a new drive. */
    const val OFF_WINDOW_MS = 60_000L
    const val CRASH_WINDOW_MS = 60_000L
    const val CRASH_STARTS = 3

    fun justSwitchedOff(s: StartState, now: Long, boot: Int) = s.offBoot == boot && s.offAtMs > 0 && now - s.offAtMs in 0 until OFF_WINDOW_MS

    /** True when a drive has started (reboot, or ignition-off since) and the dashboard has not been shown for it yet. */
    fun due(s: StartState, boot: Int) = s.pending || s.openBoot != boot

    /** Null = open the dashboard; otherwise why not. */
    fun skipReason(s: StartState, now: Long, boot: Int, ignitionOn: Boolean, enabled: Boolean, overlay: Boolean): String? = when {
        !ignitionOn && !due(s, boot) -> "already shown since the last start"
        !ignitionOn && justSwitchedOff(s, now, boot) -> "the ignition was switched off moments ago"
        !enabled -> "OPEN DASHBOARD AT START is off"
        !overlay -> "'Display over other apps' is not allowed"
        else -> null
    }

    /**
     * As the home app. A new start opens the dashboard; starts that keep repeating (a crash loop) end in another launcher.
     * With our own app list as launcher ([ownApps]), Home goes to the dashboard, and from the dashboard to the apps.
     */
    fun homeTarget(due: Boolean, shownInProcess: Boolean, recentStarts: Int, ownApps: Boolean, fromDashboard: Boolean): HomeTarget = when {
        recentStarts >= CRASH_STARTS -> HomeTarget.LAUNCHER
        due || !shownInProcess -> HomeTarget.DASHBOARD
        !ownApps -> HomeTarget.LAUNCHER
        fromDashboard -> HomeTarget.APPS
        else -> HomeTarget.DASHBOARD
    }

    fun recent(starts: List<Long>, now: Long) = starts.filter { now - it in 0 until CRASH_WINDOW_MS }
}

/**
 * Puts the dashboard on screen when the radio starts. The firmware force-stops apps at ignition-off, and a force-stopped app
 * gets no boot broadcast, alarm or job. Android does still launch the default home app, hence [HomeActivity] (opt-in).
 */
object AutoStart {
    @Volatile var shownInProcess = false
        private set

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("autostart", Context.MODE_PRIVATE)
    private fun now() = SystemClock.elapsedRealtime()

    fun state(c: Context): StartState = sp(c).let { StartState(it.getLong("offAt", 0), it.getInt("offBoot", -2), it.getBoolean("pending", false), it.getInt("openBoot", -2)) }

    // commit(), not apply(): the process may be killed within the second.
    fun ignitionOff(c: Context) { sp(c).edit().putLong("offAt", now()).putInt("offBoot", StartupJournal.bootCount(c)).putBoolean("pending", true).commit() }

    @Volatile private var onScreen = false
    @Volatile private var leftAt = 0L

    /** The dashboard is on screen. Right after ignition-off that does not count: it is still due for the next drive. */
    fun shown(c: Context) { shownInProcess = true; onScreen = true; markShown(c) }

    fun hidden() { onScreen = false; leftAt = now() }

    private fun markShown(c: Context) {
        val boot = StartupJournal.bootCount(c)
        val s = state(c)
        if (StartRules.justSwitchedOff(s, now(), boot) || !StartRules.due(s, boot)) return
        sp(c).edit().putBoolean("pending", false).putInt("openBoot", boot).commit()
    }

    /** Called from every path that notices a start or a wake-up; opens the dashboard if this is a new start and it is allowed. */
    fun wake(c: Context, why: String, ignitionOn: Boolean = false) {
        try {
            if (ignitionOn) sp(c).edit().putLong("offAt", 0).commit()
            if (onScreen) { markShown(c); return }
            val skip = StartRules.skipReason(state(c), now(), StartupJournal.bootCount(c), ignitionOn,
                (c.applicationContext as DashApp).graph.wifi.store.config.value.showAtBoot, Settings.canDrawOverlays(c))
            if (skip != null) { StartupJournal.note(c, "dashboard not opened ($why): $skip"); return }
            StartupJournal.note(c, "opening the dashboard ($why)")
            c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { StartupJournal.note(c, "! could not open the dashboard ($why): ${e.message}") }
    }

    // ------------------------------------------------------------------------------------ home app
    private fun home(c: Context) = ComponentName(c, HomeActivity::class.java)

    fun homeEnabled(c: Context) = c.packageManager.getComponentEnabledSetting(home(c)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

    /** Package of the current default home app ("android" when Android would ask). */
    fun defaultHome(c: Context): String? = try {
        c.packageManager.resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    } catch (_: Exception) { null }

    /** The other home screens on this radio. Android's own fallback in Settings is not one. */
    fun launchers(c: Context): List<ComponentName> = try {
        c.packageManager.queryIntentActivities(homeIntent(), 0).map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
            .filter { it.packageName != c.packageName && it.packageName != "com.android.settings" }
    } catch (_: Exception) { emptyList() }

    /** The launcher the Home button opens; null = the app list in Cruiser Dash itself. */
    fun launcher(c: Context): ComponentName? {
        val saved = sp(c).getString("launcher", null)?.let { ComponentName.unflattenFromString(it) } ?: return null
        return launchers(c).firstOrNull { it == saved }
    }

    fun setLauncher(c: Context, cn: ComponentName?) { sp(c).edit().putString("launcher", cn?.flattenToString()).commit() }

    fun setHomeEnabled(c: Context, on: Boolean) {
        c.packageManager.setComponentEnabledSetting(home(c),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        StartupJournal.note(c, "home app option ${if (on) "on" else "off"}; Home button opens ${launcher(c)?.packageName ?: "the dashboard"}")
    }

    /** Decides where the home screen goes, and counts dashboard starts so that a crash loop ends in another launcher. */
    fun homeTarget(c: Context): HomeTarget {
        val now = now()
        val boot = StartupJournal.bootCount(c)
        val s = state(c)
        // The firmware's own kills around ignition-off are not crashes.
        val killing = StartRules.justSwitchedOff(s, now, boot)
        val fresh = !shownInProcess
        // The clock restarts at every boot, so starts only count within the same boot.
        val saved = if (sp(c).getInt("startsBoot", -2) == boot) sp(c).getString("starts", "").orEmpty() else ""
        val starts = if (killing) emptyList() else StartRules.recent(saved.split(',').mapNotNull { it.toLongOrNull() }, now)
        val t = StartRules.homeTarget(StartRules.due(s, boot), shownInProcess, starts.size, launcher(c) == null, now - leftAt < 1_500)
        if (fresh && !killing && t == HomeTarget.DASHBOARD) sp(c).edit().putInt("startsBoot", boot).putString("starts", (starts + now).joinToString(",")).commit()
        if (starts.size >= StartRules.CRASH_STARTS) StartupJournal.note(c, "! home: ${starts.size} app starts within a minute; opening another launcher")
        return t
    }
}
