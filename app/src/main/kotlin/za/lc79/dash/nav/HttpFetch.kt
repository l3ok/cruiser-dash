package za.lc79.dash.nav

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HttpStatusException(val code: Int, detail: String) : Exception(if (detail.isBlank()) "HTTP $code" else "HTTP $code: $detail")

/** Plain HTTPS download of a small text file (follows redirects, 15 s timeouts, 1 MB limit). */
suspend fun httpGetText(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
    var u = url
    repeat(6) {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 15_000; c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", "LC79Dash")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try {
            val code = c.responseCode
            if (code in 300..399) { u = URL(URL(u), c.getHeaderField("Location") ?: error("redirect without target")).toString(); return@repeat }
            if (code != 200) {
                val body = try { c.errorStream?.use { String(it.readBytes().copyOf(400)).trim() } ?: "" } catch (_: Exception) { "" }
                val msg = Regex("\"message\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: ""
                throw HttpStatusException(code, msg)
            }
            return@withContext c.inputStream.use { it.readBytes().let { b -> if (b.size > 1_000_000) error("file too large") else String(b, Charsets.UTF_8) } }
        } finally { c.disconnect() }
    }
    error("too many redirects")
}
