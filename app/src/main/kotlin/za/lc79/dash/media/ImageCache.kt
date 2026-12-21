package za.lc79.dash.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small in-memory cache for station logos and Spotify covers; logos of favourite stations are also kept on disk. */
object ImageCache {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    private val failed = HashSet<String>()

    @Volatile private var dir: File? = null

    fun init(c: Context) { dir = File(c.filesDir, "station-art").apply { mkdirs() } }

    private fun file(url: String): File? = dir?.let { d ->
        File(d, MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })
    }

    /** Stores the picture so it shows without internet; a no-op when it is already stored. */
    suspend fun keep(url: String) {
        if (url.isBlank()) return
        withContext(Dispatchers.IO) {
            val f = file(url) ?: return@withContext
            if (f.exists()) return@withContext
            try {
                val bytes = download(url)
                val bmp = decode(bytes, 192) ?: return@withContext
                val tmp = File(f.path + ".tmp")
                tmp.writeBytes(bytes); tmp.renameTo(f)
                cache.put(url, bmp)
                synchronized(failed) { failed -= url }
            } catch (_: Exception) { }
        }
    }

    fun forget(url: String) { if (url.isNotBlank()) file(url)?.delete() }

    private fun download(url: String): ByteArray {
        val c = URL(url.replace("http://", "https://")).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 10_000
        return try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }

    private fun decode(bytes: ByteArray, maxPx: Int): Bitmap? {
        if (bytes.size > 2_000_000) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun peek(url: String): Bitmap? = if (url.isBlank()) null else cache.get(url)

    suspend fun load(url: String, maxPx: Int = 192): Bitmap? {
        if (url.isBlank()) return null
        cache.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                val stored = file(url)?.takeIf { it.exists() }
                if (stored == null && synchronized(failed) { url in failed }) return@withContext null
                val bmp = decode(stored?.readBytes() ?: download(url), maxPx)
                if (bmp != null) cache.put(url, bmp) else synchronized(failed) { failed += url }
                bmp
            } catch (e: Exception) { synchronized(failed) { failed += url }; null }
        }
    }
}
