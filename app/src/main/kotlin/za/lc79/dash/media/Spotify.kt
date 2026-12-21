package za.lc79.dash.media

import android.content.Context
import android.content.Intent
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import za.lc79.dash.wifi.KeyValues

data class SpItem(val kind: String, val uri: String, val name: String, val sub: String = "", val image: String = "")
data class SpDevice(val id: String, val name: String, val type: String = "", val active: Boolean = false)

class SpotifyException(val code: Int, msg: String) : Exception(msg)

/** Authorization Code + PKCE (no client secret on the radio), and the few Web API calls the MEDIA screen needs. */
object SpotifyAuth {
    const val REDIRECT = "cruiserdash://callback"
    const val SCOPES = "user-read-playback-state user-modify-playback-state user-read-currently-playing playlist-read-private playlist-read-collaborative user-library-read"

    fun newVerifier(): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val r = SecureRandom()
        return String(CharArray(96) { chars[r.nextInt(chars.length)] })
    }

    fun challenge(verifier: String): String =
        Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun authorizeUrl(clientId: String, verifier: String, state: String) =
        "https://accounts.spotify.com/authorize?response_type=code&client_id=${enc(clientId)}&redirect_uri=${enc(REDIRECT)}" +
            "&code_challenge_method=S256&code_challenge=${challenge(verifier)}&scope=${enc(SCOPES)}&state=${enc(state)}&show_dialog=false"

    /** The authorization code from the redirect URL, or null (also null when it carries an error or another state). */
    fun codeFrom(url: String, state: String): String? {
        if (!url.startsWith(REDIRECT)) return null
        val q = url.substringAfter('?', "").substringBefore('#')
        val m = q.split('&').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to java.net.URLDecoder.decode(it[1], "UTF-8") } }.toMap()
        if (m["state"] != state) return null
        return m["code"]
    }
    fun errorFrom(url: String): String? =
        if (url.startsWith(REDIRECT)) url.substringAfter("error=", "").substringBefore('&').takeIf { it.isNotEmpty() } else null
}

/** Picks the radio among the Spotify Connect devices: the one saved earlier, then one named like this device, then the active one. */
fun chooseDevice(devices: List<SpDevice>, savedName: String?, hardwareNames: List<String>): SpDevice? {
    savedName?.takeIf { it.isNotBlank() }?.let { n -> devices.firstOrNull { it.name == n }?.let { return it } }
    val hw = hardwareNames.map { it.lowercase() }.filter { it.length >= 3 }
    devices.firstOrNull { d -> hw.any { it in d.name.lowercase() } }?.let { return it }
    return devices.firstOrNull { it.active }
}

class SpotifyApi(private val app: Context, private val kv: KeyValues, private val savedDevice: () -> String?) {
    var clientId: String
        get() = kv.get("client")?.trim().orEmpty()
        set(v) { kv.put("client", v.trim()) }
    val loggedIn get() = !kv.get("refresh").isNullOrBlank()
    private var access = ""
    private var expiresAt = 0L
    var user: String
        get() = kv.get("user").orEmpty()
        private set(v) { kv.put("user", v) }
    var market: String
        get() = kv.get("market").orEmpty()
        private set(v) { kv.put("market", v) }

    fun logout() { kv.put("refresh", ""); kv.put("user", ""); kv.put("market", ""); access = ""; expiresAt = 0 }

    private suspend fun request(method: String, url: String, headers: Map<String, String>, body: String?, contentType: String?): Pair<Int, String> = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 15_000; c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "CruiserDash")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true
                if (contentType != null) c.setRequestProperty("Content-Type", contentType)
                c.outputStream.use { it.write(body.toByteArray()) }
            } else if (method == "PUT" || method == "POST") { c.doOutput = true; c.setFixedLengthStreamingMode(0); c.outputStream.close() }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { String(it.readBytes()) } ?: ""
            code to text
        } finally { c.disconnect() }
    }

    private fun form(vararg kvs: Pair<String, String>) = kvs.joinToString("&") { URLEncoder.encode(it.first, "UTF-8") + "=" + URLEncoder.encode(it.second, "UTF-8") }

    private fun readToken(code: Int, text: String) {
        if (code != 200) throw SpotifyException(code, runCatching { JSONObject(text).optString("error_description").ifEmpty { JSONObject(text).optString("error") } }.getOrDefault("login failed ($code)"))
        val o = JSONObject(text)
        access = o.getString("access_token")
        expiresAt = System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000
        o.optString("refresh_token").takeIf { it.isNotBlank() }?.let { kv.put("refresh", it) }
    }

    suspend fun exchange(code: String, verifier: String) {
        val (c, t) = request("POST", "https://accounts.spotify.com/api/token", emptyMap(),
            form("grant_type" to "authorization_code", "code" to code, "redirect_uri" to SpotifyAuth.REDIRECT, "client_id" to clientId, "code_verifier" to verifier),
            "application/x-www-form-urlencoded")
        readToken(c, t)
        runCatching { JSONObject(get("https://api.spotify.com/v1/me")) }.onSuccess {
            user = it.optString("display_name").ifEmpty { "Spotify" }
            market = it.optString("country")
        }
    }

    private suspend fun token(): String {
        if (access.isNotEmpty() && System.currentTimeMillis() < expiresAt - 60_000) return access
        val rt = kv.get("refresh").orEmpty()
        if (rt.isBlank()) throw SpotifyException(401, "Not logged in to Spotify.")
        val (c, t) = request("POST", "https://accounts.spotify.com/api/token", emptyMap(),
            form("grant_type" to "refresh_token", "refresh_token" to rt, "client_id" to clientId), "application/x-www-form-urlencoded")
        if (c == 400 || c == 401) { logout(); throw SpotifyException(401, "Spotify login expired. Log in again.") }
        readToken(c, t)
        return access
    }

    private suspend fun api(method: String, url: String, body: String? = null): String {
        var c = 0; var t = ""
        repeat(2) { attempt ->
            val r = request(method, url, mapOf("Authorization" to "Bearer " + token()), body, "application/json")
            c = r.first; t = r.second
            if (c == 401 && attempt == 0) { access = ""; return@repeat }
            return interpret(c, t)
        }
        return interpret(c, t)
    }

    private fun interpret(c: Int, t: String): String {
        if (c in 200..299) return t
        val msg = runCatching { JSONObject(t).getJSONObject("error").optString("message") }.getOrDefault("")
        throw SpotifyException(c, when {
            c == 403 -> "Spotify refused (403). Add your Spotify account under User Management in the developer dashboard, and Premium is needed to control playback. $msg"
            c == 404 -> "No active Spotify player. Open the Spotify app on this radio once. $msg"
            c == 429 -> "Spotify says slow down (429). Try again in a moment."
            else -> "Spotify error $c ${msg}".trim()
        })
    }
    private suspend fun get(url: String) = api("GET", url)

    // ------------------------------------------------------------------------------------ browsing
    suspend fun search(q: String): List<SpItem> =
        parseSearch(get("https://api.spotify.com/v1/search?limit=10&type=track,playlist,album,artist&q=" + URLEncoder.encode(q.trim(), "UTF-8")))

    suspend fun myPlaylists(): List<SpItem> = parsePlaylists(get("https://api.spotify.com/v1/me/playlists?limit=50"))

    suspend fun devices(): List<SpDevice> = parseDevices(get("https://api.spotify.com/v1/me/player/devices"))

    /** The tracks of a playlist (for showing the song list once it starts playing). */
    suspend fun playlistTracks(playlistUri: String): List<SpItem> {
        val id = playlistUri.substringAfterLast(':')
        val json = get("https://api.spotify.com/v1/playlists/$id/tracks?limit=100&fields=" + URLEncoder.encode("items(track(uri,name,artists(name),album(images)))", "UTF-8"))
        return parsePlaylistTracks(json)
    }

    // ------------------------------------------------------------------------------------ playback
    /** Picks the radio's own Spotify player, opening the Spotify app first when it is not listed yet. */
    private suspend fun ownDevice(): SpDevice {
        val hw = listOf(android.os.Build.MODEL.orEmpty(), android.os.Build.DEVICE.orEmpty(), android.os.Build.PRODUCT.orEmpty())
        var dev = chooseDevice(devices(), savedDevice(), hw)
        if (dev == null) {
            launchApp()
            for (i in 1..8) { delay(1_500); dev = chooseDevice(devices(), savedDevice(), hw); if (dev != null) break }
        }
        return dev ?: throw SpotifyException(404, "The Spotify app on this radio is not listed as a player. Open it once, then try again (or pick a player below).")
    }

    /** Starts [item] on the radio's own Spotify player; opens the Spotify app first when the radio is not listed yet. */
    suspend fun play(item: SpItem?): String {
        val dev = ownDevice()
        playOn(dev, item)
        return dev.name
    }

    suspend fun playOn(dev: SpDevice, item: SpItem?) {
        val body = when {
            item == null -> null
            item.kind == "track" -> JSONObject().put("uris", JSONArray().put(item.uri)).toString()
            else -> JSONObject().put("context_uri", item.uri).toString()
        }
        api("PUT", "https://api.spotify.com/v1/me/player/play?device_id=" + URLEncoder.encode(dev.id, "UTF-8"), body)
    }

    /** Starts a playlist/album from one particular track inside it (tapping a song in the song list). */
    suspend fun playOffset(contextUri: String, trackUri: String): String {
        val dev = ownDevice()
        val body = JSONObject().put("context_uri", contextUri).put("offset", JSONObject().put("uri", trackUri)).toString()
        api("PUT", "https://api.spotify.com/v1/me/player/play?device_id=" + URLEncoder.encode(dev.id, "UTF-8"), body)
        return dev.name
    }

    suspend fun shuffle(on: Boolean) {
        api("PUT", "https://api.spotify.com/v1/me/player/shuffle?state=$on")
    }

    /** "Radio" on a song: that track, then the rest of its artist's top tracks, queued up together. */
    suspend fun startRadio(seed: SpItem): String {
        val dev = ownDevice()
        val uris = radioUris(seed)
        api("PUT", "https://api.spotify.com/v1/me/player/play?device_id=" + URLEncoder.encode(dev.id, "UTF-8"), JSONObject().put("uris", JSONArray(uris)).toString())
        return dev.name
    }

    private suspend fun radioUris(seed: SpItem): List<String> {
        val trackId = seed.uri.substringAfterLast(':')
        val artistId = runCatching { JSONObject(get("https://api.spotify.com/v1/tracks/$trackId")).optJSONArray("artists")?.optJSONObject(0)?.optString("id").orEmpty() }.getOrDefault("")
        if (artistId.isBlank()) return listOf(seed.uri)
        val mkt = market.ifBlank { "ZA" }
        val top = runCatching { JSONObject(get("https://api.spotify.com/v1/artists/$artistId/top-tracks?market=" + URLEncoder.encode(mkt, "UTF-8"))) }.getOrNull() ?: return listOf(seed.uri)
        val arr = top.optJSONArray("tracks") ?: return listOf(seed.uri)
        val others = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("uri") }.filter { it.isNotBlank() && it != seed.uri }
        return (listOf(seed.uri) + others).distinct().take(10)
    }

    fun launchApp(): Boolean {
        val i = app.packageManager.getLaunchIntentForPackage(PKG) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); app.startActivity(i); return true
    }
    fun installed() = app.packageManager.getLaunchIntentForPackage(PKG) != null

    companion object {
        const val PKG = "com.spotify.music"

        fun parseSearch(json: String): List<SpItem> {
            val o = JSONObject(json); val out = ArrayList<SpItem>()
            fun items(key: String) = o.optJSONObject(key)?.optJSONArray("items")
            fun first(arr: JSONArray?) = arr?.optJSONObject(0)?.optString("url").orEmpty()
            items("playlists")?.let { for (i in 0 until it.length()) it.optJSONObject(i)?.let { p -> out += SpItem("playlist", p.optString("uri"), p.optString("name"), "playlist · " + p.optJSONObject("owner")?.optString("display_name").orEmpty(), first(p.optJSONArray("images"))) } }
            items("tracks")?.let { for (i in 0 until it.length()) it.optJSONObject(i)?.let { t -> out += SpItem("track", t.optString("uri"), t.optString("name"), artists(t.optJSONArray("artists")), first(t.optJSONObject("album")?.optJSONArray("images"))) } }
            items("albums")?.let { for (i in 0 until it.length()) it.optJSONObject(i)?.let { a -> out += SpItem("album", a.optString("uri"), a.optString("name"), "album · " + artists(a.optJSONArray("artists")), first(a.optJSONArray("images"))) } }
            items("artists")?.let { for (i in 0 until it.length()) it.optJSONObject(i)?.let { a -> out += SpItem("artist", a.optString("uri"), a.optString("name"), "artist", first(a.optJSONArray("images"))) } }
            return out.filter { it.uri.isNotBlank() }
        }

        fun parsePlaylists(json: String): List<SpItem> {
            val arr = JSONObject(json).optJSONArray("items") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { p ->
                SpItem("playlist", p.optString("uri"), p.optString("name"), p.optJSONObject("tracks")?.optInt("total")?.let { "$it tracks" } ?: "playlist", p.optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty())
            }.filter { it.uri.isNotBlank() }
        }

        fun parsePlaylistTracks(json: String): List<SpItem> {
            val arr = JSONObject(json).optJSONArray("items") ?: return emptyList()
            val out = ArrayList<SpItem>()
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i)?.optJSONObject("track") ?: continue
                val uri = t.optString("uri")
                if (uri.isBlank()) continue
                out += SpItem("track", uri, t.optString("name"), artists(t.optJSONArray("artists")), t.optJSONObject("album")?.optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty())
            }
            return out
        }

        fun parseDevices(json: String): List<SpDevice> {
            val arr = JSONObject(json).optJSONArray("devices") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .map { SpDevice(it.optString("id"), it.optString("name"), it.optString("type"), it.optBoolean("is_active")) }.filter { it.id.isNotBlank() }
        }

        private fun artists(a: JSONArray?) = if (a == null) "" else (0 until a.length()).joinToString(", ") { a.optJSONObject(it)?.optString("name").orEmpty() }
    }
}
