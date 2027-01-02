package za.lc79.dash

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * The radio's own equaliser. On TW/Topway radios the sound is shaped in the amplifier controller, outside Android, so
 * Android's equaliser would not touch the FM tuner. The factory screen does; the factory radio app opens it the same way.
 */
object Equaliser {
    val SCREEN = ComponentName("com.tw.eq", "com.tw.eq.EQActivity")

    /** The screen itself when other apps may open it, else the app's normal entry. Null when there is neither. */
    private fun intent(c: Context): Intent? {
        val pm = c.packageManager
        val direct = try { pm.getActivityInfo(SCREEN, 0).let { it.exported && it.enabled } } catch (_: Exception) { false }
        return if (direct) Intent().setComponent(SCREEN) else pm.getLaunchIntentForPackage(SCREEN.packageName)
    }

    /** False on other kinds of radio; the button is left out there. */
    fun present(c: Context): Boolean = try { c.packageManager.getPackageInfo(SCREEN.packageName, 0); true } catch (_: Exception) { false }

    /** Opens the equaliser. Returns null when it opened, else what to tell the driver. */
    fun open(c: Context): String? {
        if (!present(c)) return "This radio has no equaliser that Cruiser Dash can open."
        val i = intent(c) ?: return "This radio does not let other apps open its equaliser."
        return try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null } catch (e: Exception) { "The equaliser did not open: ${e.message}" }
    }
}
