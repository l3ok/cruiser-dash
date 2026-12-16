package za.lc79.dash.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.nav.NavListener

enum class MediaSrc { RADIO, TUNEIN, SPOTIFY, OTHER }

/** What is playing right now, whichever app is playing it. */
data class NowPlaying(
    val pkg: String = "",
    val appName: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val art: Bitmap? = null,
    val playing: Boolean = false,
    val positionMs: Long = -1,
    val durationMs: Long = -1,
    /** elapsedRealtime when [positionMs] was true, so the screen can advance it while playing. */
    val stamp: Long = 0,
    val canNext: Boolean = true,
    val canPrev: Boolean = true,
    val canSeek: Boolean = false,
    val src: MediaSrc = MediaSrc.OTHER,
    /** Notification access is needed to see other apps' media sessions; without it only the key fallback works. */
    val access: Boolean = true,
    val queue: List<String> = emptyList(),
) {
    val active: Boolean get() = pkg.isNotEmpty()
    fun position(now: Long = SystemClock.elapsedRealtime()): Long =
        if (positionMs < 0) -1 else if (playing) (positionMs + (now - stamp)).coerceAtMost(if (durationMs > 0) durationMs else Long.MAX_VALUE) else positionMs
}

/** One media session reduced to what the choice of "the" session needs. */
data class SessionInfo(val pkg: String, val playing: Boolean, val buffering: Boolean = false, val hasMetadata: Boolean = true)

/** Chooses which session to show: one that is playing, then one that is buffering, then the most recent one with metadata. */
fun pickSession(list: List<SessionInfo>, prefer: String? = null): Int {
    if (list.isEmpty()) return -1
    val playing = list.indices.filter { list[it].playing }
    if (playing.isNotEmpty()) return playing.firstOrNull { prefer != null && list[it].pkg == prefer } ?: playing.first()
    val buffering = list.indexOfFirst { it.buffering }
    if (buffering >= 0) return buffering
    list.indexOfFirst { prefer != null && it.pkg == prefer }.let { if (it >= 0) return it }
    return list.indexOfFirst { it.hasMetadata }.let { if (it >= 0) it else 0 }
}

/**
 * One view of every media session on the radio (Spotify, the vendor FM app, this app's own TuneIn player, a browser...),
 * plus transport controls. Reading other apps' sessions needs the same "Notification access" this app already uses for
 * the Google Maps strip; without it the controls fall back to plain media-key presses (no title, but skip/pause work).
 */
class MediaHub(private val app: Context, private val classify: (String) -> MediaSrc, private val ownPkg: String = app.packageName) {
    private val _now = MutableStateFlow(NowPlaying())
    val now: StateFlow<NowPlaying> = _now.asStateFlow()
    private val main = Handler(Looper.getMainLooper())
    private val msm get() = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val audio get() = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val listenerCn = ComponentName(app, NavListener::class.java)
    private var controllers: List<MediaController> = emptyList()
    private var registered = false
    @Volatile private var access = false
    @Volatile var preferPkg: String? = null
    @Volatile var lastError: String = ""

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = rebuild()
        override fun onPlaybackStateChanged(state: PlaybackState?) = rebuild()
        override fun onSessionDestroyed() { main.post { refresh() } }
        override fun onQueueChanged(queue: MutableList<android.media.session.MediaSession.QueueItem>?) = rebuild()
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> main.post { adopt(list ?: emptyList()) } }

    /** Safe to call often (also from the periodic loop): (re)registers if needed and rebuilds the state. */
    fun refresh() = main.post {
        val m = msm ?: return@post
        try {
            val list = m.getActiveSessions(listenerCn)
            access = true; lastError = ""
            if (!registered) {
                m.addOnActiveSessionsChangedListener(sessionsListener, listenerCn, main)
                registered = true
            }
            adopt(list)
        } catch (e: SecurityException) {
            access = false; registered = false
            lastError = "Notification access is needed to see what other apps are playing."
            controllers = emptyList()
            _now.value = NowPlaying(access = false)
        } catch (e: Exception) {
            lastError = "media sessions: ${e.message}"
        }
    }

    private fun adopt(list: List<MediaController>) {
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = list
        list.forEach { runCatching { it.registerCallback(callback, main) } }
        rebuild()
    }

    private fun rebuild() {
        val cs = controllers
        if (cs.isEmpty()) { _now.value = NowPlaying(access = access); return }
        val infos = cs.map {
            val st = it.playbackState?.state
            SessionInfo(it.packageName, st == PlaybackState.STATE_PLAYING, st == PlaybackState.STATE_BUFFERING || st == PlaybackState.STATE_CONNECTING, it.metadata != null)
        }
        val c = cs[pickSession(infos, preferPkg).coerceAtLeast(0)]
        val md = c.metadata
        val ps = c.playbackState
        val acts = ps?.actions ?: 0L
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1L
        _now.value = NowPlaying(
            pkg = c.packageName, appName = label(c.packageName),
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "",
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: "",
            album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
            art = art, playing = ps?.state == PlaybackState.STATE_PLAYING,
            positionMs = ps?.position?.takeIf { it >= 0 } ?: -1, durationMs = if (dur > 0) dur else -1,
            stamp = ps?.lastPositionUpdateTime?.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            canNext = acts == 0L || acts and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            canPrev = acts == 0L || acts and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            canSeek = acts and PlaybackState.ACTION_SEEK_TO != 0L,
            src = classify(c.packageName), access = true,
            queue = c.queue?.mapNotNull { it.description?.title?.toString() }?.take(60) ?: emptyList(),
        )
    }

    private fun label(pkg: String): String = try {
        val pm = app.packageManager; pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    private fun current(): MediaController? {
        val cs = controllers
        if (cs.isEmpty()) return null
        return cs.firstOrNull { it.packageName == _now.value.pkg } ?: cs.first()
    }

    // ------------------------------------------------------------------------------------ transport
    private fun key(code: Int) {
        val c = current()
        if (c != null) {
            runCatching { c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, code)); return }
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun playPause() {
        val c = current()
        val tc = c?.transportControls
        if (tc != null) { if (_now.value.playing) tc.pause() else tc.play() } else key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }
    fun next() { val tc = current()?.transportControls; if (tc != null) tc.skipToNext() else key(KeyEvent.KEYCODE_MEDIA_NEXT) }
    fun prev() { val tc = current()?.transportControls; if (tc != null) tc.skipToPrevious() else key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
    fun seek(ms: Long) { current()?.transportControls?.seekTo(ms) }
    fun playQueueItem(index: Int) {
        val c = current() ?: return
        val id = c.queue?.getOrNull(index)?.queueId ?: return
        c.transportControls.skipToQueueItem(id)
    }

    /** Pauses every session that is playing and is not [exceptPkg] (called when another source takes over). */
    fun pauseOthers(exceptPkg: String?) {
        controllers.filter { it.packageName != exceptPkg && it.playbackState?.state == PlaybackState.STATE_PLAYING }
            .forEach { runCatching { it.transportControls.pause() } }
    }

    fun sessionFor(pkg: String): MediaController? = controllers.firstOrNull { it.packageName == pkg }
    fun sessions(): List<MediaController> = controllers
}
