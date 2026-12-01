package za.lc79.dash.nav

import android.accounts.Account
import android.accounts.AccountManager
import android.accounts.AccountManagerCallback
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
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
    /** Uploads [content] as a file called [name] into the Drive folder [path] (created if needed); with [replace] an existing file of that name is overwritten. Returns the file name. */
    suspend fun upload(path: String, name: String, mime: String, content: ByteArray, replace: Boolean = false): String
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

    companion object { // read the favourites/trips folders, and create the log files the app uploads (drive.file only sees files this app made)
        const val SCOPE = "oauth2:https://www.googleapis.com/auth/drive.readonly https://www.googleapis.com/auth/drive.file" }

    private fun listed(): List<Account> =
        try { am.getAccountsByType("com.google").toList() } catch (_: SecurityException) { emptyList() }

    /**
     * Android 8+ hides accounts from apps until the user picks one in the system account chooser, so the chosen account's
     * name is stored and used directly (it need not show up in the list).
     */
    fun account(): Account? {
        val name = kv.get("account")?.takeIf { it.isNotBlank() }
        val all = listed()
        return all.firstOrNull { it.name == name } ?: name?.let { Account(it, "com.google") } ?: all.firstOrNull()
    }

    val consented get() = kv.get("consent2") == "1"

    fun refresh() {
        val a = account()
        _ui.value = AuthUi(a?.name ?: "", listed().size, consented, if (a == null) "No account chosen yet: tap SIGN IN and pick your Google account." else status)
    }

    /** Android's own account picker. */
    @Suppress("DEPRECATION")
    fun chooserIntent(): Intent =
        if (Build.VERSION.SDK_INT >= 26) AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)
        else AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), true, null, null, null, null)

    /** Returns true when the chooser result named an account. */
    fun onChosen(data: Intent?): Boolean {
        val n = data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (n.isNullOrBlank()) { note("No account was chosen."); return false }
        kv.put("account", n); kv.put("consent2", "0")
        log.add("Google account chosen")
        note("Account chosen. Asking Google for read-only Drive access…")
        return true
    }

    fun note(s: String) { setStatus(s) }

    private fun friendly(m: String) =
        if (m.contains("UnregisteredOnApiConsole", true)) "Google does not know this app yet. Register it once in Google Cloud (see the README, 'Google Drive setup')."
        else "Google refused: $m"

    private fun setStatus(s: String) { status = s; kv.put("authStatus", s); refresh() }

    /** Blocking: returns an access token or throws [DriveException] with a message fit for the screen. Call off the main thread. */
    fun token(): String {
        val a = account() ?: throw DriveException("no Google account chosen yet: tap SIGN IN in Settings")
        val b = try { am.getAuthToken(a, SCOPE, Bundle(), false, null, null).result }
        catch (e: Exception) { log.add("! token: ${e.javaClass.simpleName}: ${e.message}"); throw DriveException(friendly(e.message ?: e.javaClass.simpleName)) }
        if (b.containsKey(AccountManager.KEY_INTENT)) throw DriveException("Drive access not allowed yet: tap SIGN IN in Settings")
        val t = b.getString(AccountManager.KEY_AUTHTOKEN)
        if (t == null) { log.add("! token: no token, ${b.keySet().joinToString()} ${b.getString(AccountManager.KEY_ERROR_MESSAGE)}"); throw DriveException("Google gave no token: ${b.getString(AccountManager.KEY_ERROR_MESSAGE) ?: "unknown reason"}") }
        return t
    }

    fun invalidate(token: String) { try { am.invalidateAuthToken("com.google", token) } catch (_: Exception) {} }

    /** Shows Google's one-time "allow read-only Drive access" screen. [done] runs when it succeeded. */
    fun signIn(activity: Activity, done: () -> Unit) {
        val a = account()
        if (a == null) { setStatus("No account chosen yet."); return }
        setStatus("Waiting for Google (a permission screen should appear)…")
        try {
            am.getAuthToken(a, SCOPE, Bundle(), activity, AccountManagerCallback { fut ->
                try {
                    val b = fut.result
                    if (b.getString(AccountManager.KEY_AUTHTOKEN) != null) { kv.put("consent2", "1"); setStatus("Signed in."); log.add("Google Drive sign-in OK"); done() }
                    else { log.add("! sign-in: ${b.keySet().joinToString()}"); setStatus("Google gave no token.") }
                } catch (e: Exception) {
                    log.add("! sign-in: ${e.javaClass.simpleName}: ${e.message}")
                    setStatus("Sign-in failed: " + friendly(e.message ?: e.javaClass.simpleName))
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

    private suspend fun post(url: String, contentType: String, body: ByteArray, extra: Map<String, String> = emptyMap()): String {
        var t = auth.token()
        try { return httpPost(url, mapOf("Authorization" to "Bearer $t") + extra, contentType, body) }
        catch (e: HttpStatusException) {
            if (e.code != 401) throw DriveException(if (e.code == 403) "Drive refused (${e.message})" else e.message ?: "HTTP ${e.code}")
            auth.invalidate(t); t = auth.token()
            return httpPost(url, mapOf("Authorization" to "Bearer $t") + extra, contentType, body)
        }
    }

    private suspend fun findFile(parent: String, name: String): String? {
        val q = "name='${esc(name)}' and '$parent' in parents and trashed=false"
        return DriveJson.files(get("$api?q=${enc(q)}&fields=${enc("files(id,name)")}&pageSize=2")).firstOrNull()?.id
    }

    /** Finds or creates each folder of [path] (only folders this app made are visible to it) and returns the last one's id. */
    private suspend fun ensureFolder(path: String): String {
        var parent = "root"
        for (seg in path.split('/').map { it.trim() }.filter { it.isNotEmpty() }) {
            val q = "name='${esc(seg)}' and '$parent' in parents and mimeType='application/vnd.google-apps.folder' and trashed=false"
            val hit = DriveJson.files(get("$api?q=${enc(q)}&fields=${enc("files(id,name)")}&pageSize=5")).firstOrNull()
            parent = hit?.id ?: JSONObject(
                post(
                    "$api?fields=id", "application/json; charset=UTF-8",
                    JSONObject().put("name", seg).put("mimeType", "application/vnd.google-apps.folder").put("parents", org.json.JSONArray().put(parent)).toString().toByteArray(),
                ),
            ).getString("id")
        }
        return parent
    }

    override suspend fun upload(path: String, name: String, mime: String, content: ByteArray, replace: Boolean): String {
        val parent = ensureFolder(path)
        if (replace) findFile(parent, name)?.let { id ->
            post("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media&fields=id,name", mime, content, mapOf("X-HTTP-Method-Override" to "PATCH"))
            log.add("updated $name in Drive/$path")
            return name
        }
        val boundary = "cruiser" + System.nanoTime()
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put(parent)).toString()
        val head = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: $mime\r\n\r\n"
        val body = head.toByteArray() + content + "\r\n--$boundary--".toByteArray()
        val r = post("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name", "multipart/related; boundary=$boundary", body)
        log.add("uploaded $name to Drive/$path")
        return JSONObject(r).optString("name", name)
    }
}
