package za.lc79.dash.media

import android.content.Context
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class StreamUi(val station: Station? = null, val playing: Boolean = false, val loading: Boolean = false, val track: String = "", val error: String = "")

/**
 * Plays TuneIn streams inside the app (ExoPlayer) and publishes them as an ordinary media session, so the main-page
 * strip, the steering-wheel keys and the MEDIA screen treat them like any other player. Lives in the process, so the
 * audio keeps going when the dashboard is not on screen (the foreground service keeps the process alive).
 */
class StreamPlayer(private val app: Context, private val scope: CoroutineScope, private val onPlaying: () -> Unit = {}) {
    private val main = Handler(Looper.getMainLooper())
    private val _ui = MutableStateFlow(StreamUi())
    val ui: StateFlow<StreamUi> = _ui.asStateFlow()
    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var candidates: List<String> = emptyList()
    private var tried = 0
    private var lookup: kotlinx.coroutines.Job? = null

    private fun ensure(): ExoPlayer = player ?: run {
        val http = DefaultHttpDataSource.Factory().setUserAgent("CruiserDash").setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
        val p = ExoPlayer.Builder(app).setMediaSourceFactory(DefaultMediaSourceFactory(app).setDataSourceFactory(http))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { _ui.value = _ui.value.copy(playing = isPlaying, loading = !isPlaying && p.playbackState == Player.STATE_BUFFERING); publish() }
            override fun onPlaybackStateChanged(state: Int) { _ui.value = _ui.value.copy(loading = state == Player.STATE_BUFFERING); publish() }
            override fun onMediaMetadataChanged(m: androidx.media3.common.MediaMetadata) {
                val t = m.title?.toString().orEmpty()
                if (t.isNotBlank() && t != _ui.value.station?.name) { _ui.value = _ui.value.copy(track = t); publish() }
            }
            override fun onPlayerError(e: PlaybackException) {
                if (tried < candidates.size) { start(candidates[tried++]); return }
                _ui.value = _ui.value.copy(playing = false, loading = false, error = "Stream failed: ${e.errorCodeName}")
                publish()
            }
        })
        player = p
        session = MediaSession(app, "CruiserDashStream").also { s ->
            s.setCallback(object : MediaSession.Callback() {
                override fun onPlay() { main.post { resume() } }
                override fun onPause() { main.post { pause() } }
                override fun onStop() { main.post { stop() } }
            })
            @Suppress("DEPRECATION")
            s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        }
        p
    }

    private fun start(url: String) {
        val p = ensure()
        p.setMediaItem(MediaItem.fromUri(url)); p.prepare(); p.playWhenReady = true
    }

    /** Plays [st]; the stream URL is looked up first (network), the player is touched on the main thread. */
    fun play(st: Station) {
        _ui.value = StreamUi(station = st, loading = true)
        onPlaying()
        scope.launch { if (ImageCache.load(st.image) != null) main.post { publish() } }
        lookup?.cancel()
        lookup = scope.launch {
            val urls = try { TuneIn.resolve(st.id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                _ui.value = StreamUi(station = st, error = "Could not reach TuneIn (${e.message}). Is the hotspot on?"); main.post { publish() }; return@launch
            }
            if (urls.isEmpty()) { _ui.value = StreamUi(station = st, error = "TuneIn has no stream for this station."); main.post { publish() }; return@launch }
            main.post { if (lookup?.isCancelled == true) return@post; candidates = urls; tried = 1; start(urls[0]); publish() }
        }
    }

    fun resume() {
        val p = player
        if (p != null && p.mediaItemCount > 0) { p.playWhenReady = true; onPlaying() } else _ui.value.station?.let { play(it) }
    }
    /** Also stops a station that is still being looked up, so that it cannot start over the source chosen after it. */
    fun pause() {
        if (lookup?.isActive == true) { lookup?.cancel(); _ui.value = _ui.value.copy(loading = false); publish() }
        player?.playWhenReady = false
    }
    fun stop() {
        player?.stop(); player?.clearMediaItems()
        _ui.value = StreamUi(station = _ui.value.station); publish()
        session?.isActive = false
    }
    val isPlaying get() = _ui.value.playing

    private fun publish() = main.post {
        val s = session ?: return@post
        val u = _ui.value
        val st = u.station
        s.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, u.track.ifBlank { st?.name ?: "" })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, if (u.track.isBlank()) "TuneIn" else st?.name ?: "TuneIn")
            .apply { st?.image?.let { ImageCache.peek(it) }?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }.build())
        val state = when { u.error.isNotEmpty() -> PlaybackState.STATE_ERROR; u.playing -> PlaybackState.STATE_PLAYING; u.loading -> PlaybackState.STATE_BUFFERING; else -> PlaybackState.STATE_PAUSED }
        s.setPlaybackState(PlaybackState.Builder().setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP).build())
        s.isActive = st != null
    }

    fun release() { player?.release(); player = null; session?.release(); session = null }
}
