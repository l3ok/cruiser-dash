package za.lc79.dash.media

import java.net.URLEncoder
import org.json.JSONObject
import za.lc79.dash.nav.httpGetText

data class Station(val id: String, val name: String, val sub: String = "", val image: String = "", val bitrate: Int = 0, val formats: String = "") {
    /** "id|name|sub|image" per line in the favourites file. */
    fun encode() = listOf(id, name, sub, image).joinToString("|") { it.replace("|", "/").replace("\n", " ") }
    companion object {
        fun decode(line: String): Station? {
            val p = line.split("|")
            return if (p.size >= 2 && p[0].isNotBlank()) Station(p[0], p[1], p.getOrElse(2) { "" }, p.getOrElse(3) { "" }) else null
        }
    }
}

/**
 * TuneIn's public OPML directory (the one every car-radio app uses): search needs no account. Search.ashx lists stations,
 * Tune.ashx turns a station id into stream URLs (a direct stream, or a .pls/.m3u playlist that names one).
 */
object TuneIn {
    private const val BASE = "https://opml.radiotime.com"

    fun searchUrl(q: String) = "$BASE/Search.ashx?render=json&filter=s&query=" + URLEncoder.encode(q.trim(), "UTF-8")
    fun tuneUrl(id: String) = "$BASE/Tune.ashx?render=json&id=" + URLEncoder.encode(id, "UTF-8")
    /** Local stations by TuneIn category (c=local), popular ones (c=popular) etc. */
    fun browseUrl(category: String) = "$BASE/Browse.ashx?render=json&c=" + URLEncoder.encode(category, "UTF-8")

    /** Stations only (not shows, artists or topics), in the order TuneIn ranks them. */
    fun parseStations(json: String): List<Station> {
        val out = ArrayList<Station>()
        fun walk(arr: org.json.JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("type") == "audio" && o.optString("item") == "station") {
                    val id = o.optString("guide_id").ifEmpty { o.optString("preset_id") }
                    if (id.startsWith("s")) out += Station(
                        id, o.optString("text"), o.optString("subtext").ifEmpty { o.optString("current_track") },
                        o.optString("image").replace("http://", "https://"), o.optString("bitrate").toIntOrNull() ?: 0, o.optString("formats"),
                    )
                }
                walk(o.optJSONArray("children"))
            }
        }
        walk(JSONObject(json).optJSONArray("body"))
        return out
    }

    class Stream(val url: String, val isPlaylist: Boolean, val bitrate: Int, val reliability: Int)

    /** Stream candidates for a station, best first (reliable, then higher bitrate). */
    fun parseStreams(json: String): List<Stream> {
        val body = JSONObject(json).optJSONArray("body") ?: return emptyList()
        val out = ArrayList<Stream>()
        for (i in 0 until body.length()) {
            val o = body.optJSONObject(i) ?: continue
            val u = o.optString("url")
            if (u.isBlank() || !u.startsWith("http")) continue
            val mt = o.optString("media_type")
            out += Stream(u, isPlaylistUrl(u) || mt == "pls" || mt == "m3u" , o.optInt("bitrate"), o.optInt("reliability"))
        }
        return out.sortedWith(compareByDescending<Stream> { it.reliability }.thenByDescending { it.bitrate })
    }

    private fun isPlaylistUrl(u: String): Boolean {
        val path = u.substringBefore('?').lowercase()
        return path.endsWith(".pls") || path.endsWith(".m3u")   // .m3u8 is HLS: the player reads that itself
    }

    /** First stream URL inside a .pls / .m3u playlist, or null. */
    fun firstEntry(playlist: String): String? {
        for (raw in playlist.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("File", ignoreCase = true) && '=' in l) {
                val v = l.substringAfter('=').trim()
                if (v.startsWith("http")) return v
            } else if (l.startsWith("http")) return l
        }
        return null
    }

    suspend fun search(q: String): List<Station> = parseStations(httpGetText(searchUrl(q)))
    suspend fun browse(category: String): List<Station> = parseStations(httpGetText(browseUrl(category)))

    /** Resolves a station to a playable URL (follows one level of playlist). Returns null when TuneIn has none. */
    suspend fun resolve(id: String): List<String> {
        val urls = ArrayList<String>()
        for (s in parseStreams(httpGetText(tuneUrl(id)))) {
            if (!s.isPlaylist) { urls += s.url; continue }
            runCatching { httpGetText(s.url) }.getOrNull()?.let { firstEntry(it) }?.let { urls += it }
        }
        return urls.distinct()
    }
}
