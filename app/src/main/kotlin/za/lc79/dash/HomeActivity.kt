package za.lc79.dash

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import za.lc79.dash.util.StartupJournal

/**
 * The optional home app (disabled until switched on in Settings). Android launches the home app itself at boot and after a
 * force-stop, which is the one start that does not need a broadcast. It stays at the bottom of the screen stack, forwards to
 * the dashboard, and is itself the list of apps.
 *
 * A failing home app could lock the user out of the radio, so this uses plain views, catches everything, and hands over to
 * another launcher when starts keep repeating.
 */
class HomeActivity : Activity() {
    private class App(val cn: ComponentName, val name: String, val icon: android.graphics.drawable.Drawable)
    private var apps: List<App> = emptyList()
    private val adapter = object : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(p: Int) = apps[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, old: View?, parent: ViewGroup): View {
            val d = resources.displayMetrics.density
            val v = old as? LinearLayout ?: LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(0, (12 * d).toInt(), 0, (12 * d).toInt())
                addView(ImageView(context), LinearLayout.LayoutParams((64 * d).toInt(), (64 * d).toInt()))
                addView(TextView(context).apply { setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER; maxLines = 1 })
            }
            (v.getChildAt(0) as ImageView).setImageDrawable(apps[p].icon)
            (v.getChildAt(1) as TextView).text = apps[p].name
            return v
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StartupJournal.note(this, "home: started by Android (service running=${DashService.running}, default home=${AutoStart.defaultHome(this)})")
        setContentView(GridView(this).apply {
            numColumns = 6
            setBackgroundColor(Color.BLACK)
            adapter = this@HomeActivity.adapter
            setOnItemClickListener { _, _, p, _ ->
                apps.getOrNull(p)?.let { open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(it.cn)) }
            }
        })
    }

    private fun open(i: Intent): Boolean = try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
    catch (e: Exception) { StartupJournal.note(this, "! home could not open ${i.component?.packageName}: ${e.message}"); false }

    override fun onResume() {
        super.onResume()
        try { ContextCompat.startForegroundService(this, Intent(this, DashService::class.java)) }
        catch (e: Exception) { StartupJournal.note(this, "! home could not start the service: ${e.message}") }
        val target = try { AutoStart.homeTarget(this) } catch (e: Exception) { StartupJournal.note(this, "! home: ${e.message}"); HomeTarget.LAUNCHER }
        if (target == HomeTarget.DASHBOARD) {
            if (!AutoStart.shownInProcess) StartupJournal.note(this, "home: opening the dashboard")
            if (open(Intent(this, MainActivity::class.java))) return
        }
        if (target == HomeTarget.LAUNCHER) {
            val first = AutoStart.launcher(this)
            for (cn in listOfNotNull(first) + AutoStart.launchers(this).filter { it != first })
                if (open(Intent(Intent.ACTION_MAIN).setComponent(cn))) return
        }
        loadApps()
    }

    private fun loadApps() {
        Thread {
            val list = try {
                packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .mapNotNull { r ->
                        try { App(ComponentName(r.activityInfo.packageName, r.activityInfo.name), r.loadLabel(packageManager).toString(), r.loadIcon(packageManager)) }
                        catch (_: Throwable) { null }
                    }.sortedBy { it.name.lowercase() }
            } catch (e: Throwable) { StartupJournal.note(this, "! home could not list the apps: ${e.message}"); emptyList() }
            runOnUiThread {
                if (list.isEmpty()) open(Intent(Settings.ACTION_SETTINGS))
                else { apps = list; adapter.notifyDataSetChanged() }
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { /* a home screen has nothing behind it */ }
}
