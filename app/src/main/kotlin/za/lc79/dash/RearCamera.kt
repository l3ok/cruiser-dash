package za.lc79.dash

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * The rear camera on demand, through the radio's own reverse screen. This app never opens the camera itself: holding it
 * could keep the factory picture from appearing when reverse is selected.
 *
 * Found by reading com.tw.reverse (TS10_eclipse.20230719) from a TS18 radio:
 *  - ReverseActivity shows input 0, the rear camera. LRReverseActivity shows the other inputs.
 *  - It closes itself as soon as the radio reports "not in reverse", unless it was started with iskeypad=1, the
 *    radio's own "opened with a button" mode. Selecting reverse ends that mode, so it then closes as usual.
 *  - It reads iskeypad from the intent it was created with, even when it is reused later. A copy of ours left in the
 *    background could therefore keep the next real reverse picture on screen; NO_HISTORY makes Android discard it.
 */
object RearCamera {
    /** ABSENT: another kind of radio. OFF: switched off in the radio. CLOSED: other apps may not open it. */
    enum class State { ABSENT, OFF, CLOSED, READY }

    val SCREEN = ComponentName("com.tw.reverse", "com.tw.reverse.ReverseActivity")
    const val BY_BUTTON = "iskeypad"

    private var closeButton: View? = null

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
        State.OFF -> "The radio's own camera screen is switched off."
        State.CLOSED -> "This radio does not let other apps open its camera screen."
        State.READY -> try {
            c.startActivity(Intent().setComponent(SCREEN).putExtra(BY_BUTTON, 1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY))
            showClose(c.applicationContext)
            null
        } catch (e: Exception) { "The camera screen did not open: ${e.message}" }
    }

    /** The factory screen is full screen without a way out, so a small button over it leads back to the dashboard. */
    private fun showClose(c: Context) {
        hideClose()
        if (Build.VERSION.SDK_INT < 26 || !Settings.canDrawOverlays(c)) return
        val dp = c.resources.displayMetrics.density
        val b = TextView(c).apply {
            text = "✕  Close"; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = 32 * dp; setColor(0xB3000000.toInt()); setStroke((1.5f * dp).toInt(), 0x99FFFFFF.toInt()) }
            setPadding((26 * dp).toInt(), 0, (26 * dp).toInt(), 0)
            setOnClickListener {
                hideClose()
                try { c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            }
        }
        val p = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, (60 * dp).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = (12 * dp).toInt() }
        try { c.getSystemService(WindowManager::class.java).addView(b, p); closeButton = b } catch (_: Exception) {}
    }

    /** Called when the dashboard is back in front, however the camera screen was left. */
    fun hideClose() {
        val b = closeButton ?: return
        closeButton = null
        try { b.context.getSystemService(WindowManager::class.java).removeViewImmediate(b) } catch (_: Exception) {}
    }

    internal val closeShown get() = closeButton != null
    internal fun tapClose() { closeButton?.performClick() }
}
