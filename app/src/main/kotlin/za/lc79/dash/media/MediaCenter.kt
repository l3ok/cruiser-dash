package za.lc79.dash.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import za.lc79.dash.wifi.KeyValues

data class TuneInUi(val query: String = "", val results: List<Station> = emptyList(), val favourites: List<Station> = emptyList(), val busy: Boolean = false, val message: String = "")
data class SpotifyUi(
    val clientId: String = "", val loggedIn: Boolean = false, val user: String = "", val installed: Boolean = true, val busy: Boolean = false, val message: String = "",
    val results: List<SpItem> = emptyList(), val playlists: List<SpItem> = emptyList(), val devices: List<SpDevice> = emptyList(), val savedDevice: String = "",
    val shuffleOn: Boolean = false, val playlistUri: String = "", val playlistName: String = "", val playlistTracks: List<SpItem> = emptyList(),
)
/** The pick list behind Settings > Debug > Export system files. [items] is empty until loaded. */
data class ExportUi(val items: List<ExportItem> = emptyList(), val loading: Boolean = false, val running: Boolean = false, val message: String = "")
data class RadioUi(val tunerPkg: String? = null, val report: String = "", val message: String = "")

/** Everything behind the main-page strip and the MEDIA screen: what is playing, TuneIn, Spotify and the device radio. */
class MediaCenter(private val app: Context, private val scope: CoroutineScope, private val kv: KeyValues, private val tuneKv: KeyValues, spKv: KeyValues, private val uploadReport: suspend (String) -> Unit = {}, private val uploadFile: suspend (String, ByteArray) -> String? = { _, _ -> null }) {
    private var tunerPkg: String? = null
    val hub = MediaHub(app, { pkg -> classify(pkg) })
    val stream = StreamPlayer(app, scope, onPlaying = { tw.yielded(); hub.preferPkg = app.packageName; scope.launch { hub.pauseOthers(app.packageName) } })
    val spotify = SpotifyApi(app, spKv) { kv.get("spDevice") }
    val tw = TwRadio(scope, kv)
    private var twStarted = false

    private fun classify(pkg: String) = when {
        pkg == app.packageName -> MediaSrc.TUNEIN
        pkg == SpotifyApi.PKG -> MediaSrc.SPOTIFY
        pkg == tunerPkg || RadioProbe.isTunerPackage(pkg) -> MediaSrc.RADIO
        else -> MediaSrc.OTHER
    }

    private val _tune = MutableStateFlow(TuneInUi(favourites = loadFavs()))
    val tunein: StateFlow<TuneInUi> = _tune.asStateFlow()
    private val _sp = MutableStateFlow(SpotifyUi())
    val sp: StateFlow<SpotifyUi> = _sp.asStateFlow()
    private val _radio = MutableStateFlow(RadioUi())
    val radio: StateFlow<RadioUi> = _radio.asStateFlow()

    private val _export = MutableStateFlow(ExportUi())
    val export: StateFlow<ExportUi> = _export.asStateFlow()
    private var exportJob: kotlinx.coroutines.Job? = null

    /** The source the user last chose, shown when nothing is playing. */
    private val _selected = MutableStateFlow(runCatching { MediaSrc.valueOf(kv.get("source").orEmpty()) }.getOrDefault(MediaSrc.TUNEIN))
    val selected: StateFlow<MediaSrc> = _selected.asStateFlow()

    fun start() {
        tunerPkg = RadioProbe.findTuner(app)
        _radio.value = RadioUi(tunerPkg)
        refreshSpotifyState()
        hub.refresh()
        ImageCache.init(app)
        scope.launch { _tune.value.favourites.forEach { ImageCache.keep(it.image) } }
    }

    fun tick() { hub.refresh() }

    // ------------------------------------------------------------------------------------ switching
    /** Switches the car audio to [src]. Returns a short message when the user has to pick something first, else null. */
    fun switchTo(src: MediaSrc): String? {
        _selected.value = src; kv.put("source", src.name)
        when (src) {
            MediaSrc.TUNEIN -> {
                hub.pauseOthers(app.packageName)
                val st = stream.ui.value.station ?: lastStation()
                    ?: return "Pick a TuneIn station"
                if (stream.ui.value.station == null) stream.play(st) else if (!stream.isPlaying) stream.resume()
            }
            MediaSrc.SPOTIFY -> {
                tw.yielded(); stream.pause(); hub.pauseOthers(SpotifyApi.PKG)
                if (spotify.loggedIn) scope.launch { runCatching { spotify.play(null) }.onFailure { setSp(message = it.message.orEmpty()) } }
                else if (!spotify.launchApp()) return "Spotify is not installed on this radio"
            }
            MediaSrc.RADIO -> {
                stream.pause(); hub.pauseOthers(tunerPkg)
                if (tw.open() == null) tw.resume()
                else if (!openRadioApp()) return "No tuner app found on this radio."
            }
            MediaSrc.OTHER -> {}
        }
        return null
    }

    /** The RADIO tab is showing / hidden: connect to (or release) the head unit's FM tuner. */
    fun radioShown(shown: Boolean) {
        // stays connected after the tab closes: the main-page strip keeps steering the tuner
        if (!shown || tw.open() != null) return
        // Something else is playing: hand over to the radio instead of only silencing it.
        if (stream.isPlaying || stream.ui.value.loading || hub.now.value.playing) switchTo(MediaSrc.RADIO)
    }

    fun openRadioApp(): Boolean {
        val i = tunerPkg?.let { app.packageManager.getLaunchIntentForPackage(it) } ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); app.startActivity(i); return true
    }

    fun probe() {
        scope.launch {
            val r = RadioProbe.report(app, hub) + "\n\ntuner message trace:\n" + tw.traceText()
            _radio.value = RadioUi(tunerPkg, r, "Probe done. Uploaded to Drive if signed in.")
            runCatching { uploadReport(r) }
        }
    }

    /** Just the boot/user-restriction/device-owner report — seconds, not minutes. Use Export system files only when the APKs themselves are needed. */
    fun exportReportOnly() {
        _radio.value = _radio.value.copy(message = "Collecting the report…")
        scope.launch {
            val ok = runCatching { uploadReport(RadioProbe.bootReport(app)) }.isSuccess
            _radio.value = _radio.value.copy(message = if (ok) "Report uploaded to Drive." else "Report upload failed (sign in to Drive in Settings?)")
        }
    }

    fun loadExportList() {
        if (_export.value.running || _export.value.loading) return
        _export.value = ExportUi(loading = true)
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _export.value = try { ExportUi(RadioProbe.exportCandidates(app)) }
            catch (e: Exception) { ExportUi(message = "Could not list the files: ${e.message}") }
        }
    }

    /** Uploads the chosen items (in 4 MB parts: Drive's simple upload is limited), with the boot report if asked. */
    fun exportSelected(ids: Set<String>, withReport: Boolean) {
        if (_export.value.running) return
        val items = _export.value.items.filter { it.id in ids }
        if (items.isEmpty() && !withReport) { _export.value = _export.value.copy(message = "Nothing selected."); return }
        fun say(m: String, running: Boolean = true) { _export.value = _export.value.copy(message = m, running = running) }
        say("Starting…")
        exportJob = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var parts = 0; var failed = 0; var done = 0
            try {
                if (withReport) runCatching { uploadReport(RadioProbe.bootReport(app)) }.onFailure { failed++ }
                val files = items.flatMap { it.files }.distinct()
                val chunk = 4 * 1024 * 1024
                for (f in files) {
                    try {
                        val n = ((f.length() + chunk - 1) / chunk).toInt()
                        f.inputStream().use { input ->
                            val buf = ByteArray(chunk)
                            for (i in 0 until n) {
                                var len = 0
                                while (len < chunk) { val got = input.read(buf, len, chunk - len); if (got < 0) break; len += got }
                                val r = uploadFile(exportName(f) + if (n > 1) ".part%02d".format(i + 1) else "", buf.copyOf(len))
                                if (r == null || !r.startsWith("Uploaded")) failed++ else parts++
                                ensureActive()
                                say("File ${done + 1} of ${files.size}: ${f.name}, part ${i + 1} of $n")
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { failed++ }
                    done++
                }
                say("Done: $done files, $parts parts uploaded" + if (failed > 0) ", $failed failed (sign in to Drive in Settings?)" else ".", false)
            } catch (e: kotlinx.coroutines.CancellationException) {
                say("Stopped after $done files.", false); throw e
            }
        }
    }

    fun stopExport() { exportJob?.cancel() }

    // ------------------------------------------------------------------------------------ TuneIn
    private fun loadFavs() = tuneKv.get("fav").orEmpty().lineSequence().mapNotNull { Station.decode(it) }.toList()
    private fun saveFavs(l: List<Station>) { tuneKv.put("fav", l.joinToString("\n") { it.encode() }); _tune.value = _tune.value.copy(favourites = l) }
    private fun lastStation() = tuneKv.get("last")?.let { Station.decode(it) }

    fun isFavourite(st: Station) = _tune.value.favourites.any { it.id == st.id }
    fun toggleFavourite(st: Station) {
        val f = _tune.value.favourites
        val old = f.firstOrNull { it.id == st.id }
        if (old != null) { saveFavs(f - old); ImageCache.forget(old.image) }
        else { saveFavs(f + st); scope.launch { ImageCache.keep(st.image) } }
    }

    fun tuneClearResults() { _tune.value = _tune.value.copy(query = "", results = emptyList(), message = "") }

    fun tuneSearch(q: String) {
        if (q.isBlank()) return
        _tune.value = _tune.value.copy(query = q, busy = true, message = "")
        scope.launch {
            try {
                val r = TuneIn.search(q)
                _tune.value = _tune.value.copy(results = r, busy = false, message = if (r.isEmpty()) "No stations found for \"$q\"." else "")
            } catch (e: Exception) {
                _tune.value = _tune.value.copy(busy = false, message = "Search failed: ${e.message}. The radio needs internet (hotspot).")
            }
        }
    }

    fun playStation(st: Station) {
        tuneKv.put("last", st.encode()); _selected.value = MediaSrc.TUNEIN; kv.put("source", MediaSrc.TUNEIN.name)
        hub.pauseOthers(app.packageName)
        stream.play(st)
    }

    // ------------------------------------------------------------------------------------ Spotify
    private fun setSp(busy: Boolean? = null, message: String? = null, f: (SpotifyUi) -> SpotifyUi = { it }) {
        _sp.value = f(_sp.value).let { it.copy(busy = busy ?: it.busy, message = message ?: it.message) }
    }

    fun refreshSpotifyState() {
        _sp.value = _sp.value.copy(clientId = spotify.clientId, loggedIn = spotify.loggedIn, user = spotify.user, installed = spotify.installed(), savedDevice = kv.get("spDevice").orEmpty(), shuffleOn = kv.get("spShuffle") == "1")
    }

    fun spSetClient(id: String) { spotify.clientId = id; refreshSpotifyState() }

    private var verifier = ""
    private var state = ""

    /** The login page address, or null (with a message) when no Client ID is saved yet. */
    fun spLoginUrl(): String? {
        if (spotify.clientId.isBlank()) { setSp(message = "Paste your Spotify Client ID first."); return null }
        verifier = SpotifyAuth.newVerifier(); state = SpotifyAuth.newVerifier().take(16)
        return SpotifyAuth.authorizeUrl(spotify.clientId, verifier, state)
    }

    /** Called with every address the login page tries to open; true when it was the final redirect (then the page closes). */
    fun spOnRedirect(url: String): Boolean {
        if (!url.startsWith(SpotifyAuth.REDIRECT)) return false
        val code = SpotifyAuth.codeFrom(url, state)
        if (code == null) { setSp(message = "Spotify login failed: ${SpotifyAuth.errorFrom(url) ?: "no code returned"}"); return true }
        setSp(busy = true, message = "Finishing login…")
        scope.launch {
            try { spotify.exchange(code, verifier); refreshSpotifyState(); setSp(false, "Logged in as ${spotify.user}."); spPlaylists() }
            catch (e: Exception) { setSp(false, e.message ?: "Login failed") }
        }
        return true
    }

    fun spLogout() { spotify.logout(); _sp.value = _sp.value.copy(results = emptyList(), playlists = emptyList(), devices = emptyList()); refreshSpotifyState(); setSp(message = "Logged out.") }

    fun spSearch(q: String) {
        if (q.isBlank()) return
        setSp(true, "")
        scope.launch {
            try { val r = spotify.search(q); setSp(false, if (r.isEmpty()) "Nothing found for \"$q\"." else "") { it.copy(results = r, playlistTracks = emptyList()) } }
            catch (e: Exception) { setSp(false, e.message ?: "Search failed") }
        }
    }

    fun spPlaylists() {
        setSp(true, "")
        scope.launch {
            try { val r = spotify.myPlaylists(); setSp(false, if (r.isEmpty()) "No playlists in this account." else "") { it.copy(playlists = r, results = emptyList(), playlistTracks = emptyList()) } }
            catch (e: Exception) { setSp(false, e.message ?: "Could not load playlists") }
        }
    }

    fun spPlay(item: SpItem) {
        _selected.value = MediaSrc.SPOTIFY; kv.put("source", MediaSrc.SPOTIFY.name)
        tw.yielded(); stream.pause(); hub.pauseOthers(SpotifyApi.PKG)
        setSp(true, "Starting ${item.name}…") { it.copy(playlistUri = if (item.kind == "playlist") item.uri else "", playlistName = if (item.kind == "playlist") item.name else "", playlistTracks = emptyList()) }
        scope.launch {
            try {
                val d = spotify.play(item); setSp(false, "Playing on $d")
                if (item.kind == "playlist") runCatching { spotify.playlistTracks(item.uri) }.onSuccess { tracks -> setSp { it.copy(playlistTracks = tracks) } }
            } catch (e: Exception) { setSp(false, e.message ?: "Could not start playback") }
        }
    }

    /** Starts one song from the song list of the playlist that is currently playing. */
    fun spPlayPlaylistTrack(track: SpItem) {
        val ctx = _sp.value.playlistUri
        if (ctx.isBlank()) { spPlay(track); return }
        _selected.value = MediaSrc.SPOTIFY; kv.put("source", MediaSrc.SPOTIFY.name)
        tw.yielded(); stream.pause(); hub.pauseOthers(SpotifyApi.PKG)
        setSp(true, "Starting ${track.name}…")
        scope.launch {
            try { val d = spotify.playOffset(ctx, track.uri); setSp(false, "Playing on $d") }
            catch (e: Exception) { setSp(false, e.message ?: "Could not start playback") }
        }
    }

    /** Starts a "radio" based on [item]: that song, then its artist's other top tracks. */
    fun spRadio(item: SpItem) {
        _selected.value = MediaSrc.SPOTIFY; kv.put("source", MediaSrc.SPOTIFY.name)
        tw.yielded(); stream.pause(); hub.pauseOthers(SpotifyApi.PKG)
        setSp(true, "Starting radio on ${item.name}…") { it.copy(playlistUri = "", playlistName = "", playlistTracks = emptyList()) }
        scope.launch {
            try { val d = spotify.startRadio(item); setSp(false, "Radio playing on $d") }
            catch (e: Exception) { setSp(false, e.message ?: "Could not start radio") }
        }
    }

    fun spShuffleToggle() {
        val on = !_sp.value.shuffleOn
        kv.put("spShuffle", if (on) "1" else "0")
        setSp { it.copy(shuffleOn = on) }
        scope.launch { runCatching { spotify.shuffle(on) }.onFailure { setSp(message = it.message.orEmpty()) } }
    }

    fun spDevices() {
        scope.launch {
            try { val d = spotify.devices(); setSp(false, if (d.isEmpty()) "No Spotify players found. Open the Spotify app on the radio." else "") { it.copy(devices = d) } }
            catch (e: Exception) { setSp(false, e.message ?: "Could not list players") }
        }
    }

    fun spChooseDevice(d: SpDevice) { kv.put("spDevice", d.name); refreshSpotifyState(); setSp(message = "This radio's player is \"${d.name}\".") }
}
