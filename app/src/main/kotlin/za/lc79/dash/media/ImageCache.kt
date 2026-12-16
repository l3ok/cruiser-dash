package za.lc79.dash.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small in-memory cache for station logos and Spotify covers (no image library: they are tiny and few). */
object ImageCache {
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.byteCount }
    private val failed = HashSet<String>()

    fun peek(url: String): Bitmap? = if (url.isBlank()) null else cache.get(url)

    suspend fun load(url: String, maxPx: Int = 192): Bitmap? {
        if (url.isBlank()) return null
        cache.get(url)?.let { return it }
        if (synchronized(failed) { url in failed }) return null
        return withContext(Dispatchers.IO) {
            try {
                val c = URL(url.replace("http://", "https://")).openConnection() as HttpURLConnection
                c.connectTimeout = 8_000; c.readTimeout = 10_000
                val bytes = try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
                if (bytes.size > 2_000_000) return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= maxPx) sample *= 2
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                if (bmp != null) cache.put(url, bmp) else synchronized(failed) { failed += url }
                bmp
            } catch (e: Exception) { synchronized(failed) { failed += url }; null }
        }
    }
}
