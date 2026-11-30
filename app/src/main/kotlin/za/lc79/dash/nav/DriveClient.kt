package za.lc79.dash.nav

import android.accounts.Account
import android.accounts.AccountManager
import android.accounts.AccountManagerCallback
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import java.net.URLEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import za.lc79.dash.wifi.EventLog
import za.lc79.dash.wifi.KeyValues

class DriveException(msg: String) : Exception(msg)

data class DriveFile(val id: String, val name: String, val mime: String = "")

data class AuthUi(val account: String = "", val accounts: Int = 0, val granted: Boolean = false, val status: String = "")

/** Where the favourites and trip files come from. Faked in tests. */
interface DriveSource {
    /** Files (not sub-folders) directly inside the Drive folder at [path], e.g. "cruiser/favs", sorted by name. */
    suspend fun list(path: String): List<DriveFile>
    suspend fun read(f: DriveFile): String
    /** True once the user has signed in, so background syncs can run without asking. */
    fun autoSyncAllowed(): Boolean
}

object DriveJson {
    fun files(text: String): List<DriveFile> {
        val a = JSONObject(text).optJSONArray("files") ?: return emptyList()
        return (0 until a.length()).map { val o = a.getJSONObject(it); DriveFile(o.getString("id"), o.optString("name"), o.optString("mimeType")) }
    }
}

/**
 * The Google account that is already signed in on the radio, used through Android's AccountManager (no password, no API
 * key in the app). The user gives one-time read-only Drive permission with SIGN IN; afterwards tokens are fetched silently.
 */
class DriveAuth(private val ctx: Context, private val kv: KeyValues, private val log: EventLog) {
    private val am = AccountManager.get(ctx)
    private val _ui = MutableStateFlow(AuthUi())
    val ui: StateFlow<AuthUi> = _ui.asStateFlow()
    private var status = kv.get("authStatus") ?: ""

    companion object { const val SCOPE = "oauth2:https://www.googleapis.com/auth/drive.readonly" }

    fun hasPermission() = ctx.checkSelfPermission(android.Manifest.permission.GET_ACCOUNTS) == PackageManager.PERMISSION_GRANTED

    private fun accounts(): List<Account> =
        try { if (hasPermission()) am.getAccountsByType("com.google").toList() else emptyList() } catch (_: SecurityException) { emptyList() }

    fun account(): Account? {
        val all = accounts()
        return all.firstOrNull { it.name == kv.get("account") } ?: all.firstOrNull()
    }

    val consented get() = kv.get("consent") == "1"

    fun refresh() {
        val a = account()
        val st = when {
            !hasPermission() -> "Tap SIGN IN and allow access to accounts."
            a == null -> "No Google account found on this radio."
            else -> status
        }
        _ui.value = AuthUi(a?.name ?: "", accounts().size, consented, st)
    }

    fun cycle() {
        val all = accounts(); if (all.size < 2) return
        val i = all.indexOfFirst { it.name == account()?.name }
        kv.put("account", all[(i + 1) % all.size].name); kv.put("consent", "0"); setStatus("Tap SIGN IN to allow Drive for this account.")
    }

    private fun setStatus(s: String) { status = s; kv.put("authStatus", s); refresh() }

    /** Blocking: returns an access token or throws [DriveException] with a message fit for the screen. Call off the main thread. */
    fun token(): String {
        val a = account() ?: throw DriveException("no Google account available (allow account access in Settings > SIGN IN)")
        val b = try { am.getAuthToken(a, SCOPE, Bundle(), false, null, null).result }
        catch (e: Exception) { log.add("! token: ${e.javaClass.simpleName}: ${e.message}"); throw DriveException("Google refused: ${e.message ?: e.javaClass.simpleName}") }
        if (b.containsKey(AccountManager.KEY_INTENT)) throw DriveException("Drive access not allowed yet: tap SIGN IN in Settings")
        val t = b.getString(AccountManager.KEY_AUTHTOKEN)
        if (t == null) { log.add("! token: no token, ${b.keySet().joinToString()} ${b.getString(AccountManager.KEY_ERROR_MESSAGE)}"); throw DriveException("Google gave no token: ${b.getString(AccountManager.KEY_ERROR_MESSAGE) ?: "unknown reason"}") }
        return t
    }

    fun invalidate(token: String) { try { am.invalidateAuthToken("com.google", token) } catch (_: Exception) {} }

    /** Shows Google's one-time "allow read-only Drive access" screen. [done] runs when it succeeded. */
    fun signIn(activity: Activity, done: () -> Unit) {
        val a = account()
        if (a == null) { setStatus("No Google account found on this radio."); return }
        setStatus("Waiting for Google…")
        try {
            am.getAuthToken(a, SCOPE, Bundle(), activity, AccountManagerCallback { fut ->
                try {
                    val b = fut.result
                    if (b.getString(AccountManager.KEY_AUTHTOKEN) != null) { kv.put("consent", "1"); setStatus("Signed in."); log.add("Google Drive sign-in OK"); done() }
                    else { log.add("! sign-in: ${b.keySet().joinToString()}"); setStatus("Google gave no token.") }
                } catch (e: Exception) {
                    log.add("! sign-in: ${e.javaClass.simpleName}: ${e.message}")
                    setStatus("Sign-in failed: ${e.message ?: e.javaClass.simpleName}")
                }
            }, null)
        } catch (e: Exception) { setStatus("Sign-in failed: ${e.message}") }
    }
}

class GoogleDrive(private val auth: DriveAuth, private val log: EventLog) : DriveSource {
    private val api = "https://www.googleapis.com/drive/v3/files"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun esc(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    override fun autoSyncAllowed() = auth.consented

    private suspend fun get(url: String): String {
        var t = auth.token()
        try { return httpGetText(url, mapOf("Authorization" to "Bearer $t")) }
        catch (e: HttpStatusException) {
            if (e.code != 401) throw DriveException(if (e.code == 403) "Drive refused (${e.message}); the Google Cloud app may not be set up" else e.message ?: "HTTP ${e.code}")
            auth.invalidate(t); t = auth.token()
            return httpGetText(url, mapOf("Authorization" to "Bearer $t"))
        }
    }

    override suspend fun list(path: String): List<DriveFile> {
        var parent = "root"
        for (seg in path.split('/').map { it.trim() }.filter { it.isNotEmpty() }) {
            val q = "name='${esc(seg)}' and '$parent' in parents and mimeType='application/vnd.google-apps.folder' and trashed=false"
            val hit = DriveJson.files(get("$api?q=${enc(q)}&fields=${enc("files(id,name)")}&pageSize=5")).firstOrNull()
                ?: throw DriveException("folder \"$path\" not found in My Drive (missing \"$seg\")")
            parent = hit.id
        }
        val q = "'$parent' in parents and trashed=false and mimeType!='application/vnd.google-apps.folder'"
        return DriveJson.files(get("$api?q=${enc(q)}&fields=${enc("files(id,name,mimeType)")}&orderBy=name&pageSize=200"))
    }

    override suspend fun read(f: DriveFile): String = get(
        when (f.mime) {
            "application/vnd.google-apps.spreadsheet" -> "$api/${f.id}/export?mimeType=${enc("text/csv")}"
            "application/vnd.google-apps.document" -> "$api/${f.id}/export?mimeType=${enc("text/plain")}"
            else -> "$api/${f.id}?alt=media"
        },
    )
}
