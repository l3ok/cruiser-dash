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

    /** Files worth reverse engineering to learn how the tuner is driven: the tuner app's APK(s) and TW framework jars. */
    fun exportableFiles(c: Context): List<java.io.File> {
        val out = ArrayList<java.io.File>()
        val pkg = findTuner(c)
        if (pkg != null) {
            try {
                val ai = c.packageManager.getApplicationInfo(pkg, 0)
                out += java.io.File(ai.sourceDir)
                ai.splitSourceDirs?.forEach { out += java.io.File(it) }
            } catch (_: Exception) {}
        }
        try {
            java.io.File("/system/framework").listFiles()?.filter { f -> f.isFile && f.name.lowercase().let { n -> n.startsWith("tw") || "twutil" in n || n.contains("john") } }?.let { out += it }
        } catch (_: Throwable) {}
        return out.filter { it.canRead() && it.length() in 1..80_000_000L }
    }

    /** Names of every installed com.tw.* / android.tw.* package (the TW head-unit stack). */
    fun twPackages(c: Context): List<String> = installed(c).map { it.packageName }.filter { it.startsWith("com.tw.") || it.startsWith("android.tw") || it.startsWith("com.flyview") }.sorted()
}
