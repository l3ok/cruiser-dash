package za.lc79.dash.nav

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import za.lc79.dash.DashApp

/**
 * Reads Google Maps' ongoing navigation notification (needs "Notification access", granted by the user in system
 * settings). Nothing is sent anywhere and no other app's notifications are read or stored.
 */
class NavListener : NotificationListenerService() {
    private val nav get() = (application as DashApp).graph.nav
    private var lastIgnored = ""

    override fun onListenerConnected() {
        nav.setListener(true, "bound by Android")
        // Android binds this service by itself right after boot, even when BOOT_COMPLETED never reaches the app,
        // so it is the earliest reliable moment to get the background service (OBD, Victron, Wi-Fi) going.
        if (!za.lc79.dash.DashService.running) {
            za.lc79.dash.util.StartupJournal.note(this, "service was NOT running; starting it from the notification listener")
            try { androidx.core.content.ContextCompat.startForegroundService(this, android.content.Intent(this, za.lc79.dash.DashService::class.java)) }
            catch (e: Exception) { za.lc79.dash.util.StartupJournal.note(this, "! could not start the service from the listener: ${e.message}") }
            za.lc79.dash.AutoStart.wake(this, "restarted by the notification listener")
        }
        try {
            val all = activeNotifications ?: emptyArray()
            nav.log.add("${all.size} notifications active, ${all.count { it.packageName == MAPS }} from Google Maps")
            all.forEach { handle(it) }
        } catch (e: Exception) { nav.log.add("! reading active notifications: ${e.message}") }
    }

    override fun onListenerDisconnected() {
        nav.setListener(false, "unbound by Android")
        try { requestRebind(android.content.ComponentName(this, NavListener::class.java)) } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == MAPS && isNavigation(sbn)) nav.clear("notification removed")
    }

    private fun isNavigation(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        return sbn.isOngoing && (n.category == Notification.CATEGORY_NAVIGATION || (n.channelId ?: "").contains("navigation", ignoreCase = true))
    }

    @Suppress("DEPRECATION")
    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName != MAPS) return
        val n = sbn.notification
        val e = n.extras
        val texts = ArrayList<String>()
        for (k in listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_INFO_TEXT)) {
            e?.getCharSequence(k)?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it }
        }
        var arrow: Bitmap? = null
        // Maps draws its notification with custom views, so also read the text and image out of those.
        for (rv in listOfNotNull(n.contentView, n.bigContentView, n.headsUpContentView)) {
            try {
                val root = rv.apply(applicationContext, FrameLayout(applicationContext))
                scrape(root, texts) { if (arrow == null) arrow = it }
            } catch (_: Exception) {}
        }
        if (arrow == null) arrow = try { n.getLargeIcon()?.loadDrawable(applicationContext)?.let(::toBitmap) } catch (_: Exception) { null }
        val why = when {
            !isNavigation(sbn) && texts.none { Regex("""\d\s?(m|km|mi|ft)\b""").containsMatchIn(it) } -> "not a navigation notification"
            !sbn.isOngoing -> "not ongoing"
            else -> null
        }
        if (why != null) {
            val d = "maps notification ignored ($why): channel=${n.channelId} category=${n.category} ongoing=${sbn.isOngoing} texts=${texts.size}"
            if (d != lastIgnored) { lastIgnored = d; nav.log.add(d) }
            return
        }
        nav.update(texts.distinct(), arrow)
    }

    private fun scrape(v: View, out: MutableList<String>, onImage: (Bitmap) -> Unit) {
        when (v) {
            is TextView -> v.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
            is ImageView -> v.drawable?.let { d -> try { onImage(toBitmap(d)) } catch (_: Exception) {} }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) scrape(v.getChildAt(i), out, onImage)
    }

    private fun toBitmap(d: Drawable): Bitmap {
        if (d is BitmapDrawable && d.bitmap != null) return d.bitmap
        val w = d.intrinsicWidth.coerceAtLeast(1).coerceAtMost(256); val h = d.intrinsicHeight.coerceAtLeast(1).coerceAtMost(256)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, w, h); d.draw(Canvas(it)) }
    }

    companion object { const val MAPS = "com.google.android.apps.maps" }
}
