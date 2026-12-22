package za.lc79.dash.media

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager

/**
 * Android has no public FM tuner API, and every head unit ships its own tuner app. This finds the tuner app(s) on the
 * radio and writes down what they expose (exported components, whether they publish a media session and a queue of
 * presets), so a station scan can be wired to the real interface instead of guessed.
 */
object RadioProbe {
    private val NAME_HINTS = listOf("radio", "fmrad", ".fm", "tuner", "rds", "dab", "spotify", "tunein")
    /** Exact package names seen on Android head units; the generic hints above catch the rest. */
    private val KNOWN_TUNERS = listOf("com.tw.radio", "com.android.fmradio", "com.sprd.fmradio", "com.syu.radio", "com.microntek.radio", "com.mediatek.fmradio", "com.nxp.radio", "com.hct.radio")

    fun isTunerPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        if ("tunein" in p || "spotify" in p || "airadio" in p) return false   // internet radio apps, not the FM tuner
        return p in KNOWN_TUNERS || listOf("radio", "fmrad", "tuner").any { it in p } || p.endsWith(".fm")
    }

    @Suppress("DEPRECATION")
    private fun installed(c: Context): List<PackageInfo> = try {
        c.packageManager.getInstalledPackages(PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS)
    } catch (_: Exception) { c.packageManager.getInstalledPackages(0) }

    /** The tuner app to launch for RADIO: a known one first, then any matching package that has a launcher icon. */
    fun findTuner(c: Context): String? {
        val pm = c.packageManager
        val pkgs = installed(c).map { it.packageName }.filter { isTunerPackage(it) && pm.getLaunchIntentForPackage(it) != null }
        return KNOWN_TUNERS.firstOrNull { it in pkgs } ?: pkgs.firstOrNull()
    }

    fun report(c: Context, hub: MediaHub?): String {
        val pm = c.packageManager
        val sb = StringBuilder()
        sb.appendLine("Cruiser Dash radio probe  ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (${android.os.Build.DEVICE}) android ${android.os.Build.VERSION.SDK_INT}")
        sb.appendLine("feature android.hardware.broadcastradio=${pm.hasSystemFeature("android.hardware.broadcastradio")}")
        sb.appendLine("chosen tuner app: ${findTuner(c)}")
        sb.appendLine("spotify installed: ${pm.getLaunchIntentForPackage(SpotifyApi.PKG) != null}")
        sb.appendLine()
        val hits = installed(c).filter { i -> NAME_HINTS.any { it in i.packageName.lowercase() } || (pm.getApplicationLabel(i.applicationInfo).toString().lowercase().let { l -> listOf("radio", "fm", "tuner").any { it in l } }) }
        for (i in hits) {
            val label = pm.getApplicationLabel(i.applicationInfo)
            sb.appendLine("== ${i.packageName}  \"$label\"  v${i.versionName}  launcher=${pm.getLaunchIntentForPackage(i.packageName)?.component?.flattenToShortString()}")
            i.activities?.filter { it.exported }?.forEach { sb.appendLine("  activity ${it.name}") }
            i.services?.filter { it.exported }?.forEach { sb.appendLine("  service  ${it.name}  perm=${it.permission}") }
            i.receivers?.filter { it.exported }?.forEach { sb.appendLine("  receiver ${it.name}  perm=${it.permission}") }
            i.providers?.filter { it.exported }?.forEach { sb.appendLine("  provider ${it.authority}  read=${it.readPermission}") }
        }
        if (hits.isEmpty()) sb.appendLine("no radio/FM/tuner/Spotify/TuneIn packages found")
        sb.appendLine()
        sb.appendLine("vendor framework (TW head units drive the tuner through android.tw.john.TWUtil):")
        try {
            val k = Class.forName("android.tw.john.TWUtil")
            sb.appendLine("  TWUtil present, loader=${k.classLoader}")
            k.declaredMethods.sortedBy { it.name }.forEach { sb.appendLine("  method ${it.name}(${it.parameterTypes.joinToString { t -> t.simpleName }}) : ${it.returnType.simpleName}") }
        } catch (e: Throwable) { sb.appendLine("  TWUtil not reachable: ${e.javaClass.simpleName} ${e.message}") }
        for (d in listOf("/system/framework", "/system/app", "/system/priv-app", "/system/lib", "/vendor/lib")) {
            val n = try { java.io.File(d).list()?.filter { f -> f.lowercase().let { "tw" in it.take(4) || "radio" in it || "fmr" in it || "tuner" in it } }?.sorted() } catch (_: Throwable) { null }
            sb.appendLine("  $d: ${n?.joinToString(" ") ?: "unreadable"}")
        }
        sb.appendLine("  TW packages: ${twPackages(c).joinToString(" ")}")
        sb.appendLine()
        sb.appendLine("media sessions:")
        val ss = hub?.sessions().orEmpty()
        if (ss.isEmpty()) sb.appendLine("  none visible (${hub?.lastError.orEmpty().ifEmpty { "nothing is playing" }})")
        for (s in ss) {
            sb.appendLine("  ${s.packageName} state=${s.playbackState?.state} title=${s.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)} playlist=${s.queueTitle}")
            s.queue?.take(40)?.forEach { sb.appendLine("    queue #${it.queueId} ${it.description?.title} / ${it.description?.subtitle}") }
        }
        return sb.toString()
    }

    /** Names of every installed com.tw.* / android.tw.* package (the TW head-unit stack). */
    fun twPackages(c: Context): List<String> = installed(c).map { it.packageName }.filter { it.startsWith("com.tw.") || it.startsWith("android.tw") || it.startsWith("com.flyview") }.sorted()

    /** Who the system would wake at power-up and how: receivers for the boot/ignition broadcasts, HOME apps, boot-related settings, properties. */
    fun bootReport(c: Context): String {
        val pm = c.packageManager
        val sb = StringBuilder("Cruiser Dash boot probe ${android.os.Build.MODEL} sdk ${android.os.Build.VERSION.SDK_INT}\n")
        fun sh(cmd: String): String = try {
            val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd)); val t = p.inputStream.bufferedReader().readText(); p.waitFor(); t
        } catch (e: Throwable) { "(failed: ${e.message})" }
        for (a in listOf("android.intent.action.BOOT_COMPLETED", "android.intent.action.LOCKED_BOOT_COMPLETED", "android.intent.action.QUICKBOOT_POWERON",
            "com.unisound.intent.action.ACC_ON", "com.unisound.intent.action.ACC_OFF", "android.intent.action.USER_PRESENT", "android.intent.action.ACTION_POWER_CONNECTED")) {
            sb.append("\n== receivers for $a\n")
            try { pm.queryBroadcastReceivers(android.content.Intent(a), 0).forEach { sb.append(" ${it.activityInfo.packageName}/${it.activityInfo.name}\n") } } catch (e: Throwable) { sb.append(" failed: ${e.message}\n") }
        }
        sb.append("\n== HOME activities\n")
        try { pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0).forEach { sb.append(" ${it.activityInfo.packageName}/${it.activityInfo.name}\n") } } catch (_: Throwable) {}
        sb.append("\n== notification listeners / accessibility (enabled)\n")
        sb.append(" listeners=${android.provider.Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners")}\n")
        sb.append(" accessibility=${android.provider.Settings.Secure.getString(c.contentResolver, "enabled_accessibility_services")}\n")
        for ((name, uri) in listOf("global" to android.provider.Settings.Global.CONTENT_URI, "secure" to android.provider.Settings.Secure.CONTENT_URI, "system" to android.provider.Settings.System.CONTENT_URI)) {
            sb.append("\n== settings $name (boot/auto/acc/tw/launch/start/sleep/power/standby)\n")
            try {
                c.contentResolver.query(uri, arrayOf("name", "value"), null, null, null)?.use { cur ->
                    val re = Regex("boot|auto|acc|tw|launch|start|sleep|power|standby|whitelist|keep", RegexOption.IGNORE_CASE)
                    while (cur.moveToNext()) { val n = cur.getString(0) ?: continue; if (re.containsMatchIn(n)) sb.append(" $n=${cur.getString(1)?.take(200)}\n") }
                }
            } catch (e: Throwable) { sb.append(" failed: ${e.message}\n") }
        }
        sb.append("\n== adb / usb / developer state\n")
        for (k in listOf("adb_enabled", "development_settings_enabled", "usb_mass_storage_enabled")) sb.append(" global.$k=${android.provider.Settings.Global.getString(c.contentResolver, k)}\n")
        sb.append(sh("getprop | grep -i -E 'adb|usb|debug|secure|ro.build.type|ro.debuggable|persist.sys'"))
        sb.append("\n== user restrictions (what would make USB debugging snap back off)\n")
        try {
            val um = c.getSystemService(Context.USER_SERVICE) as android.os.UserManager
            val b = um.userRestrictions
            if (b.isEmpty) sb.append(" none active\n")
            for (k in b.keySet()) if (b.getBoolean(k)) sb.append(" $k=true" + if (k == android.os.UserManager.DISALLOW_DEBUGGING_FEATURES) "   <-- this is the one that blocks USB debugging\n" else "\n")
        } catch (e: Throwable) { sb.append(" failed: ${e.message}\n") }
        sb.append("\n== device owner / profile owner (who could be imposing that restriction)\n")
        try {
            val dpm = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
            sb.append(" this app sees itself as device owner=${dpm.isDeviceOwnerApp(c.packageName)}\n")
            for (p in installed(c).map { it.packageName }.distinct()) {
                val owner = try { dpm.isDeviceOwnerApp(p) } catch (_: Throwable) { false }
                val profOwner = try { dpm.isProfileOwnerApp(p) } catch (_: Throwable) { false }
                if (owner || profOwner) sb.append(" $p: deviceOwner=$owner profileOwner=$profOwner\n")
            }
        } catch (e: Throwable) { sb.append(" failed: ${e.message}\n") }
        sb.append("\n== activities/services/receivers with factory|engineer|adb|debug|password in name (system apps)\n")
        try {
            pm.getInstalledPackages(PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS).filter { (it.applicationInfo?.flags ?: 0) and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 }.forEach { pi ->
                val names = (pi.activities?.map { it.name }.orEmpty() + pi.services?.map { it.name }.orEmpty() + pi.receivers?.map { it.name }.orEmpty()).filter { Regex("factory|engineer|adb|debug|passw|usbmode|devopt", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                if (names.isNotEmpty()) sb.append(" ${pi.packageName}: ${names.joinToString(", ")}\n")
            }
        } catch (e: Throwable) { sb.append(" failed: ${e.message}\n") }
        sb.append("\n== getprop (selected)\n").append(sh("getprop | grep -i -E 'boot|acc|tw|sleep|sprd|build.fingerprint|quick|hibernat|autorun|launch'"))
        sb.append("\n== running processes\n").append(sh("ps -A 2>/dev/null | head -150"))
        sb.append("\n== system apps (com.tw*, unisound, launcher, sprd, persistent)\n")
        installed(c).filter { val n = it.packageName; n.startsWith("com.tw") || n.startsWith("android.tw") || n.contains("unisound") || n.contains("launcher", true) || n.contains("sprd") || n.contains("flyview") || n.contains("eckom") || n.contains("xtlibrary") }.sortedBy { it.packageName }.forEach {
            val ai = it.applicationInfo
            sb.append(" ${it.packageName} v${it.versionName} ${ai?.sourceDir} persistent=${ai != null && (ai.flags and android.content.pm.ApplicationInfo.FLAG_PERSISTENT) != 0} uid=${ai?.uid}\n")
        }
        sb.append("\n== /system/etc/permissions + default-permissions + sysconfig hits\n").append(sh("ls /system/etc/permissions /system/etc/sysconfig /system/etc/default-permissions /vendor/etc/permissions 2>/dev/null | grep -i -E 'tw|unisound|launcher|white|auto|boot' | head -50"))
        sb.append("\n== /system/priv-app, /system/app names (tw/launcher)\n").append(sh("ls /system/priv-app /system/app /vendor/app /product/app /product/priv-app 2>/dev/null | grep -i -E 'tw|launcher|unisound|boot|auto|keep|manager|float' | head -60"))
        return sb.toString()
    }

    /** Words that mark a package as probably worth looking at; these are listed first. Nothing is left out. */
    private val LIKELY = listOf("com.tw", "android.tw", "setting", "factory", "engineer", "adb", "usb", "debug", "unisound", "sprd", "radio", "tuner", "launcher", "dofun")
    private val SYSTEM_DIRS = listOf("/system/framework", "/system/bin", "/system/etc/init", "/vendor/bin", "/vendor/etc/init", "/system/etc", "/vendor/etc")

    /**
     * Everything that can be exported: every installed package's APK(s) and every readable file in the folders where the
     * firmware's own logic lives. Nothing is filtered or size-capped; the user picks what to send.
     */
    fun exportCandidates(c: Context): List<ExportItem> {
        val pm = c.packageManager
        val out = ArrayList<ExportItem>()
        for (i in installed(c)) {
            val ai = i.applicationInfo ?: continue
            val files = (listOf(ai.sourceDir) + ai.splitSourceDirs.orEmpty()).filterNotNull().map { java.io.File(it) }.filter { it.canRead() }
            if (files.isEmpty()) continue
            val label = pm.getApplicationLabel(ai).toString().ifBlank { i.packageName }
            out += ExportItem(i.packageName, label, "${i.packageName}  v${i.versionName ?: "?"}", files, files.sumOf { it.length() },
                LIKELY.any { i.packageName.contains(it, true) } && i.packageName != c.packageName, ExportGroup.APP)
        }
        for (dir in SYSTEM_DIRS) {
            val files = try { java.io.File(dir).listFiles() } catch (_: Throwable) { null } ?: continue
            for (f in files) {
                if (!f.isFile || !f.canRead() || f.length() == 0L) continue
                val n = f.name.lowercase()
                out += ExportItem(f.path, f.name, dir, listOf(f), f.length(),
                    n.startsWith("tw") || "twutil" in n || "john" in n || "goc" in n || "sleep" in n || "adb" in n || "usb" in n, ExportGroup.FILE)
            }
        }
        return sortForExport(out)
    }
}

enum class ExportGroup { APP, FILE }

data class ExportItem(val id: String, val label: String, val sub: String, val files: List<java.io.File>, val size: Long, val likely: Boolean, val group: ExportGroup)

internal fun sortForExport(l: List<ExportItem>): List<ExportItem> =
    l.sortedWith(compareByDescending<ExportItem> { it.likely }.thenBy { it.group }.thenBy { it.label.lowercase() })

/** The name a file gets in Drive; the folder is part of it because many APKs are all called base.apk. */
fun exportName(f: java.io.File): String = "sys-${f.parentFile?.name.orEmpty()}-${f.name}"
