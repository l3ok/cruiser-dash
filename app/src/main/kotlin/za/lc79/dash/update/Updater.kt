package za.lc79.dash.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import za.lc79.dash.nav.HttpStatusException
import za.lc79.dash.nav.httpDownload
import za.lc79.dash.nav.httpGetText
import za.lc79.dash.wifi.EventLog
import za.lc79.dash.wifi.KeyValues

data class ReleaseInfo(
    val tag: String, val number: Int, val notes: String,
    val assetName: String, val assetApiUrl: String, val assetUrl: String, val size: Long,
)

object ReleaseParser {
    /** Parses GitHub's "latest release" JSON. The tag must contain the release number (v26 -> 26) and the release an .apk asset. */
    fun parse(json: String): ReleaseInfo? {
        val o = JSONObject(json)
        val tag = o.optString("tag_name")
        val number = Regex("""\d+""").find(tag)?.value?.toIntOrNull() ?: return null
        val assets = o.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk", ignoreCase = true))
                return ReleaseInfo(tag, number, o.optString("body").trim(), a.getString("name"), a.optString("url"), a.optString("browser_download_url"), a.optLong("size"))
        }
        return null
    }

    fun isValidRepo(s: String) = Regex("""[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+""").matches(s.trim())
}

data class UpdateUi(
    val current: Int = 0,
    val repo: String = Updater.DEFAULT_REPO,
    val token: String = "",
    val status: String = "",
    val latest: ReleaseInfo? = null,
    val available: Boolean = false,
    val busy: Boolean = false,
    val progress: Int = -1,           // percent while downloading, else -1
    val downloaded: Boolean = false,
)

/**
 * Checks the GitHub releases of the app's repository and installs a newer APK. A private repository needs a read-only
 * fine-grained token (typed in Settings); a public one needs nothing. Android only accepts the update when it is signed
 * with the same key as the installed app, so a wrong file cannot replace it.
 */
class Updater(
    private val ctx: Context,
    private val kv: KeyValues,
    private val log: EventLog,
    private val current: Int,
) {
    companion object { const val DEFAULT_REPO = "l3ok/cruiser-dash" }

    private val _ui = MutableStateFlow(
        UpdateUi(current = current, repo = kv.get("repo")?.ifBlank { null } ?: DEFAULT_REPO, token = kv.get("token") ?: "", status = ""),
    )
    val ui: StateFlow<UpdateUi> = _ui.asStateFlow()

    fun setConfig(repo: String, token: String) {
        val r = repo.trim().ifEmpty { DEFAULT_REPO }; val t = token.trim()
        kv.put("repo", r); kv.put("token", t)
        _ui.value = _ui.value.copy(repo = r, token = t)
    }

    private fun headers(token: String, accept: String) = buildMap {
        put("Accept", accept); put("X-GitHub-Api-Version", "2022-11-28")
        if (token.isNotBlank()) put("Authorization", "Bearer $token")
    }

    private fun apk(info: ReleaseInfo) = File(File(ctx.cacheDir, "updates"), "cruiser-dash-${info.number}.apk")

    suspend fun check(manual: Boolean = true) {
        val u = _ui.value
        if (u.busy) return
        if (!ReleaseParser.isValidRepo(u.repo)) { _ui.value = u.copy(status = "The repository must look like owner/name."); return }
        _ui.value = u.copy(busy = true, status = if (manual) "Checking…" else u.status)
        try {
            val json = httpGetText("https://api.github.com/repos/${u.repo}/releases/latest", headers(u.token, "application/vnd.github+json"))
            val info = ReleaseParser.parse(json)
            if (info == null) { _ui.value = _ui.value.copy(busy = false, status = "The latest release has no .apk file.", latest = null, available = false); return }
            val newer = info.number > current
            val have = newer && apk(info).exists()
            _ui.value = _ui.value.copy(
                busy = false, latest = info, available = newer, downloaded = have, progress = -1,
                status = if (newer) "Update available: ${info.tag}" else "Up to date (version $current).",
            )
            if (newer) log.add("update: ${info.tag} available (installed $current)")
        } catch (e: HttpStatusException) {
            val msg = when (e.code) {
                404 -> if (u.token.isBlank()) "Not found. If the repository is private, add a token." else "Not found: check the repository name, the token's access, and that a release exists."
                401 -> "The token was rejected: create a new one."
                403 -> "GitHub refused (${e.message}). Rate limit, or the token lacks access."
                else -> e.message ?: "HTTP ${e.code}"
            }
            _ui.value = _ui.value.copy(busy = false, status = msg)
            log.add("! update check: $msg")
        } catch (e: Exception) {
            _ui.value = _ui.value.copy(busy = false, status = "Could not reach GitHub: ${e.message ?: e.javaClass.simpleName}")
            log.add("! update check: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    suspend fun download() {
        val u = _ui.value
        val info = u.latest ?: return
        if (u.busy) return
        _ui.value = u.copy(busy = true, progress = 0, status = "Downloading ${info.tag}…")
        try {
            val file = apk(info)
            File(ctx.cacheDir, "updates").listFiles()?.forEach { it.delete() }
            val authed = u.token.isNotBlank() && info.assetApiUrl.isNotBlank()
            httpDownload(
                if (authed) info.assetApiUrl else info.assetUrl,
                if (authed) headers(u.token, "application/octet-stream") else emptyMap(), file,
            ) { done, total -> if (total > 0) _ui.value = _ui.value.copy(progress = (done * 100 / total).toInt()) }
            val pi = ctx.packageManager.getPackageArchiveInfo(file.path, 0)
            @Suppress("DEPRECATION")
            val ok = pi != null && pi.packageName == ctx.packageName && pi.versionCode > current
            if (!ok) { file.delete(); _ui.value = _ui.value.copy(busy = false, progress = -1, status = "The download is not a newer version of this app."); return }
            _ui.value = _ui.value.copy(busy = false, progress = -1, downloaded = true, status = "Downloaded ${info.tag}. Tap INSTALL.")
            log.add("update: downloaded ${info.tag} (${file.length()} bytes)")
        } catch (e: Exception) {
            _ui.value = _ui.value.copy(busy = false, progress = -1, downloaded = false, status = "Download failed: ${e.message ?: e.javaClass.simpleName}")
            log.add("! update download: ${e.javaClass.simpleName} ${e.message}")
        }
    }

    fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Intent that opens the system installer on the downloaded file, or null when nothing is downloaded. */
    fun installIntent(): Intent? {
        val info = _ui.value.latest ?: return null
        val f = apk(info).takeIf { it.exists() } ?: return null
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun unknownSourcesIntent(): Intent =
        Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:${ctx.packageName}"))

    fun note(s: String) { _ui.value = _ui.value.copy(status = s) }
}
