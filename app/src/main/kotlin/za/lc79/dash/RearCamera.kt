package za.lc79.dash

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * The rear camera on demand, through the radio's own camera app. This app never opens the camera itself: holding it
 * could keep the factory picture from appearing when reverse is selected.
 *
 * On TW radios the screen is com.tw.reverse's "stream media" activity, switched on and off by "Stream media app" in the
 * factory settings (found by reading that settings app).
 */
object RearCamera {
    /** ABSENT: another kind of radio. OFF: the factory settings have it switched off. CLOSED: other apps may not open it. */
    enum class State { ABSENT, OFF, CLOSED, READY }

    val SCREEN = ComponentName("com.tw.reverse", "com.tw.reverse.StreamMediaActivity")

    fun state(c: Context): State {
        val pm = c.packageManager
        val a = try { pm.getActivityInfo(SCREEN, PackageManager.MATCH_DISABLED_COMPONENTS) } catch (_: Exception) { return State.ABSENT }
        val on = when (pm.getComponentEnabledSetting(SCREEN)) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> a.enabled
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }
        return if (!on) State.OFF else if (!a.exported) State.CLOSED else State.READY
    }

    /** Opens the camera screen. Returns null when it opened, else what to tell the driver. */
    fun open(c: Context): String? = when (state(c)) {
        State.ABSENT -> "This radio has no camera screen that Cruiser Dash can open."
        State.OFF -> "The radio's camera screen is off. Switch on \"Stream media app\" in the radio's factory settings."
        State.CLOSED -> "This radio does not let other apps open its camera screen."
        State.READY -> try { c.startActivity(Intent().setComponent(SCREEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null }
            catch (e: Exception) { "The camera screen did not open: ${e.message}" }
    }
}
