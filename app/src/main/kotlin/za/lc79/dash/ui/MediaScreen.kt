package za.lc79.dash.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import za.lc79.dash.media.MediaSrc
import za.lc79.dash.media.NowPlaying
import za.lc79.dash.media.RadioUi
import za.lc79.dash.media.SpItem
import za.lc79.dash.media.SpotifyUi
import za.lc79.dash.media.Station
import za.lc79.dash.media.StreamUi
import za.lc79.dash.media.TuneInUi

/** Everything the media strip and the MEDIA screen can do; the activity/ViewModel fills it in. */
data class MediaActions(
    val onPlayPause: () -> kotlin.Unit = {}, val onNext: () -> kotlin.Unit = {}, val onPrev: () -> kotlin.Unit = {},
    val onSeek: (Long) -> kotlin.Unit = {}, val onQueueItem: (Int) -> kotlin.Unit = {},
    val onSwitch: (MediaSrc) -> String? = { null }, val onAllowAccess: () -> kotlin.Unit = {},
    val onOpenRadio: () -> kotlin.Unit = {}, val onProbe: () -> kotlin.Unit = {}, val onExportTuner: () -> kotlin.Unit = {}, val onReportOnly: () -> kotlin.Unit = {},
    val onTuneSearch: (String) -> kotlin.Unit = {}, val onPlayStation: (Station) -> kotlin.Unit = {}, val onToggleFav: (Station) -> kotlin.Unit = {},
    val onStopStream: () -> kotlin.Unit = {}, val onTuneClear: () -> kotlin.Unit = {},
    val onSpClient: (String) -> kotlin.Unit = {}, val onSpLoginUrl: () -> String? = { null }, val onSpRedirect: (String) -> Boolean = { false },
    val onSpLogout: () -> kotlin.Unit = {}, val onSpSearch: (String) -> kotlin.Unit = {}, val onSpPlaylists: () -> kotlin.Unit = {},
    val onSpPlay: (SpItem) -> kotlin.Unit = {}, val onSpDevices: () -> kotlin.Unit = {}, val onSpChoose: (za.lc79.dash.media.SpDevice) -> kotlin.Unit = {},
    val onSpShuffle: () -> kotlin.Unit = {}, val onSpPlaylistTrack: (SpItem) -> kotlin.Unit = {}, val onSpRadio: (SpItem) -> kotlin.Unit = {},
    val onTwShown: (Boolean) -> kotlin.Unit = {}, val onTwSeek: (Boolean) -> kotlin.Unit = {}, val onTwStep: (Boolean) -> kotlin.Unit = {},
    val onTwBand: (Int) -> kotlin.Unit = {}, val onTwTune: (Int) -> kotlin.Unit = {}, val onTwPreset: (Int) -> kotlin.Unit = {},
    val onTwScan: () -> kotlin.Unit = {}, val onTwStopScan: () -> kotlin.Unit = {}, val onTwAuto: () -> kotlin.Unit = {}, val onTwOff: () -> kotlin.Unit = {}, val onTwResume: () -> kotlin.Unit = {},
    val onOpenSpotifyApp: () -> kotlin.Unit = {}, val onOpenUrl: (String) -> kotlin.Unit = {},
)

// ---------------------------------------------------------------------------------------------- icons
private enum class Ic { PLAY, PAUSE, NEXT, PREV }

@Composable
private fun TransportButton(ic: Ic, size: Float, primary: Boolean = false, enabled: Boolean = true, onClick: () -> kotlin.Unit) {
    val d = scaledDp(size)
    Box(
        Modifier.size(d).clip(CircleShape).background(if (primary) C.Red else Color.Transparent)
            .border(1.dp, if (primary) C.Red else C.Border, CircleShape).clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (!enabled) C.Track else C.Text
        Canvas(Modifier.size(d * 0.46f)) {
            val w = this.size.width; val h = this.size.height
            fun tri(x0: Float, dir: Float): Path = Path().apply { moveTo(x0, 0f); lineTo(x0 + dir * w * 0.62f, h / 2); lineTo(x0, h); close() }
            when (ic) {
                Ic.PLAY -> drawPath(Path().apply { moveTo(w * 0.15f, 0f); lineTo(w, h / 2); lineTo(w * 0.15f, h); close() }, tint)
                Ic.PAUSE -> { drawRect(tint, Offset(w * 0.12f, 0f), androidx.compose.ui.geometry.Size(w * 0.28f, h)); drawRect(tint, Offset(w * 0.6f, 0f), androidx.compose.ui.geometry.Size(w * 0.28f, h)) }
                Ic.NEXT -> { drawPath(tri(0f, 1f), tint); drawPath(tri(w * 0.38f, 1f), tint); drawRect(tint, Offset(w * 0.92f, 0f), androidx.compose.ui.geometry.Size(w * 0.08f, h)) }
                Ic.PREV -> { drawPath(tri(w, -1f), tint); drawPath(tri(w * 0.62f, -1f), tint); drawRect(tint, Offset(0f, 0f), androidx.compose.ui.geometry.Size(w * 0.08f, h)) }
            }
        }
    }
}

private fun srcName(s: MediaSrc) = when (s) { MediaSrc.RADIO -> "RADIO"; MediaSrc.TUNEIN -> "TUNEIN"; MediaSrc.SPOTIFY -> "SPOTIFY"; MediaSrc.OTHER -> "MEDIA" }

private fun mmss(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "${s / 60}:${"%02d".format(s % 60)}" }

// ---------------------------------------------------------------------------------------------- main page strip
/** True when the head unit's FM tuner is the thing to show/steer (RADIO chosen, tuner connected, nothing else playing). */
private fun fmActive(selected: MediaSrc, tw: za.lc79.dash.media.TwUi, now: NowPlaying) =
    selected == MediaSrc.RADIO && tw.active && !(now.active && now.playing && now.src != MediaSrc.RADIO)

private fun fmLine(tw: za.lc79.dash.media.TwUi) = "${tw.bandText} ${tw.freqText()}" + if (tw.ps.isNotBlank()) "  ·  ${tw.ps}" else ""

/** Small square picture: cover art / station logo from [bmp] or [url], else a letter for the source. */
@Composable
private fun Thumb(bmp: android.graphics.Bitmap?, url: String, fallback: String, size: Float) {
    val loaded by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(bmp ?: za.lc79.dash.media.ImageCache.peek(url), bmp, url) {
        if (bmp == null && url.isNotBlank()) value = za.lc79.dash.media.ImageCache.load(url)
    }
    val d = scaledDp(size)
    Box(Modifier.size(d).clip(RoundedCornerShape(scaledDp(8f))).background(C.Track), contentAlignment = Alignment.Center) {
        val b = bmp ?: loaded
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(fallback, color = C.Dim, fontSize = scaledSp(size * 0.36f), fontFamily = Cond)
    }
}

private fun srcGlyph(s: MediaSrc) = when (s) { MediaSrc.RADIO -> "FM"; MediaSrc.TUNEIN -> "TI"; MediaSrc.SPOTIFY -> "SP"; MediaSrc.OTHER -> "♪" }

/** Up to four one-tap choices for the source being shown: preset stations, favourites or playlists. */
private fun quickPicks(src: MediaSrc, tw: za.lc79.dash.media.TwUi, tune: TuneInUi, sp: SpotifyUi, stream: StreamUi, a: MediaActions): List<Triple<String, Boolean, () -> kotlin.Unit>> = when (src) {
    MediaSrc.RADIO -> tw.found.ifEmpty { tw.presets }.take(4).map { st -> Triple(st.name.ifBlank { tw.freqText(st.freq, st.band) }, st.freq == tw.freq) { a.onTwTune(st.freq) } }
    MediaSrc.TUNEIN -> tune.favourites.take(4).map { st -> Triple(st.name, st.id == stream.station?.id) { a.onPlayStation(st) } }
    MediaSrc.SPOTIFY -> if (!sp.loggedIn) emptyList() else
        listOf(Triple("SHUFFLE", sp.shuffleOn, a.onSpShuffle)) +
            if (sp.playlists.isEmpty()) listOf(Triple("LOAD MY PLAYLISTS", false, a.onSpPlaylists)) else sp.playlists.take(3).map { p -> Triple(p.name, p.uri == sp.playlistUri) { a.onSpPlay(p) } }
    MediaSrc.OTHER -> emptyList()
}

/** Player at the top of the dashboard's right column: what is playing, transport, quick picks and the three sources. Tap the text for NOW PLAYING. */
@Composable
fun MediaStrip(
    now: NowPlaying, selected: MediaSrc, a: MediaActions, modifier: Modifier, tw: za.lc79.dash.media.TwUi = za.lc79.dash.media.TwUi(), stream: StreamUi = StreamUi(),
    tune: TuneInUi = TuneInUi(), sp: SpotifyUi = SpotifyUi(), onOpenNow: () -> kotlin.Unit = {}, onOpen: () -> kotlin.Unit,
) {
    var hint by remember { mutableStateOf("") }
    val fmMode = fmActive(selected, tw, now)
    val shown = if (fmMode) MediaSrc.RADIO else if (now.active) now.src else selected
    Card(modifier, padding = 8f) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Thumb(if (fmMode) null else now.art, if (fmMode) "" else if (now.src == MediaSrc.TUNEIN) stream.station?.image.orEmpty() else "", srcGlyph(shown), 52f)
                Spacer(Modifier.width(scaledDp(10f)))
                Column(Modifier.weight(1f).clickable { onOpenNow() }) {
                    val line1 = when {
                        hint.isNotEmpty() -> hint
                        fmMode -> fmLine(tw)
                        now.active && now.title.isNotBlank() -> now.title
                        now.active -> now.appName
                        !now.access -> "Allow access to see what is playing"
                        else -> "Nothing playing"
                    }
                    Text(line1, color = C.Text, fontSize = scaledSp(18f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val line2 = when {
                        fmMode -> "device radio"
                        now.active -> listOf(now.artist, now.appName).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                        else -> "pick a source below"
                    }
                    Text(line2, color = C.Dim, fontSize = scaledSp(13f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!now.access && !fmMode) { Button("ALLOW") { a.onAllowAccess() }; Spacer(Modifier.width(scaledDp(6f))) }
                TransportButton(Ic.PREV, 46f) { if (fmMode) a.onTwSeek(false) else a.onPrev() }
                Spacer(Modifier.width(scaledDp(6f)))
                val playing = if (fmMode) tw.audioOn else now.playing
                TransportButton(if (playing) Ic.PAUSE else Ic.PLAY, 52f, primary = true) { if (fmMode) { if (tw.audioOn) a.onTwOff() else a.onTwResume() } else a.onPlayPause() }
                Spacer(Modifier.width(scaledDp(6f)))
                TransportButton(Ic.NEXT, 46f) { if (fmMode) a.onTwSeek(true) else a.onNext() }
            }
            if (!fmMode && now.durationMs > 0 && now.positionMs >= 0) TrackBar(now)
            val picks = quickPicks(shown, tw, tune, sp, stream, a)
            if (picks.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
                for ((text, on, go) in picks) Chip(text, Modifier.weight(1f), on, go)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(6f)), verticalAlignment = Alignment.CenterVertically) {
                for (s in listOf(MediaSrc.RADIO, MediaSrc.TUNEIN, MediaSrc.SPOTIFY)) Chip(srcName(s), Modifier.weight(1f), shown == s) { hint = a.onSwitch(s).orEmpty(); if (hint.isNotEmpty()) onOpen() }
                Chip("MORE") { onOpen() }
            }
        }
    }
}

/** Thin progress line with elapsed and total time. */
@Composable
private fun TrackBar(now: NowPlaying) {
    var clock by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(now.playing) { while (now.playing) { clock = android.os.SystemClock.elapsedRealtime(); delay(1_000) } }
    val pos = now.position(clock).coerceAtLeast(0)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(mmss(pos), size = 11f)
        Box(Modifier.weight(1f).padding(horizontal = scaledDp(8f)).height(scaledDp(4f)).clip(RoundedCornerShape(50)).background(C.Track)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((pos.toFloat() / now.durationMs).coerceIn(0f, 1f)).background(C.Red))
        }
        Label(mmss(now.durationMs), size = 11f)
    }
}

// ---------------------------------------------------------------------------------------------- full screen
private enum class Tab(val label: String) { NOW("NOW PLAYING"), RADIO("RADIO"), TUNEIN("TUNEIN"), SPOTIFY("SPOTIFY") }

@Composable
fun MediaScreen(
    now: NowPlaying, selected: MediaSrc, tune: TuneInUi, stream: StreamUi, sp: SpotifyUi, radio: RadioUi, a: MediaActions, tw: za.lc79.dash.media.TwUi = za.lc79.dash.media.TwUi(), forceNow: Boolean = false, onClose: () -> kotlin.Unit,
) {
    var tab by remember { mutableStateOf(if (forceNow) Tab.NOW else when (if (now.active) now.src else selected) { MediaSrc.RADIO -> Tab.RADIO; MediaSrc.TUNEIN -> Tab.TUNEIN; MediaSrc.SPOTIFY -> Tab.SPOTIFY; else -> Tab.NOW }) }
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            Column(Modifier.fillMaxSize().padding(scaledDp(12f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    for (t in Tab.values()) Choice(t.label, tab == t) { tab = t }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) { Button("CLOSE", onClose) }
                }
                if (tab != Tab.NOW) MiniNow(now, selected, tw, a)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        Tab.NOW -> NowTab(now, a)
                        Tab.RADIO -> RadioTab(now, radio, a, tw)
                        Tab.TUNEIN -> TuneInTab(tune, stream, a)
                        Tab.SPOTIFY -> SpotifyTab(sp, a)
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniNow(now: NowPlaying, selected: MediaSrc, tw: za.lc79.dash.media.TwUi, a: MediaActions) {
    val fm = fmActive(selected, tw, now)
    Card(Modifier.fillMaxWidth(), padding = 6f) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (fm) fmLine(tw) else if (now.active) now.title.ifBlank { now.appName } else "Nothing playing", color = C.Text, fontSize = scaledSp(15f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (fm) Label("device radio", size = 11f) else if (now.active) Label(listOf(now.artist, now.appName).filter { it.isNotBlank() }.distinct().joinToString(" · "), size = 11f)
            }
            TransportButton(Ic.PREV, 40f) { if (fm) a.onTwSeek(false) else a.onPrev() }; Spacer(Modifier.width(scaledDp(6f)))
            val playing = if (fm) tw.audioOn else now.playing
            TransportButton(if (playing) Ic.PAUSE else Ic.PLAY, 46f, primary = true) { if (fm) { if (tw.audioOn) a.onTwOff() else a.onTwResume() } else a.onPlayPause() }; Spacer(Modifier.width(scaledDp(6f)))
            TransportButton(Ic.NEXT, 40f) { if (fm) a.onTwSeek(true) else a.onNext() }
        }
    }
}

@Composable
private fun NowTab(now: NowPlaying, a: MediaActions) {
    var clock by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(now.playing) { while (true) { clock = android.os.SystemClock.elapsedRealtime(); delay(500) } }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(scaledDp(16f))) {
        Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(scaledDp(12f))).background(C.Card).border(1.dp, C.Border, RoundedCornerShape(scaledDp(12f))), contentAlignment = Alignment.Center) {
            if (now.art != null) Image(now.art.asImageBitmap(), "cover art", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Label(if (now.active) srcName(now.src) else "NO MEDIA", size = 18f)
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            if (!now.access) {
                Card(Modifier.fillMaxWidth()) { Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("To show and control what other apps play, allow notification access.", Modifier.weight(1f), size = 13f, color = C.Warn)
                    Button("ALLOW") { a.onAllowAccess() }
                } }
            }
            Text(if (now.active) now.title.ifBlank { now.appName } else "Nothing playing", color = C.Text, fontSize = scaledSp(30f), fontFamily = Cond, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (now.artist.isNotBlank()) Text(now.artist, color = C.Text, fontSize = scaledSp(20f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (now.album.isNotBlank()) Label(now.album, size = 14f)
            if (now.active) Label("from ${now.appName}", size = 12f)
            val pos = now.position(clock)
            if (pos >= 0 && now.durationMs > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(mmss(pos), size = 13f)
                    Box(Modifier.weight(1f).padding(horizontal = scaledDp(10f)).height(scaledDp(14f)).clip(RoundedCornerShape(50)).background(C.Track)
                        .pointerTap { f -> if (now.canSeek) a.onSeek((f * now.durationMs).toLong()) }) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((pos.toFloat() / now.durationMs).coerceIn(0f, 1f)).background(C.Red))
                    }
                    Label(mmss(now.durationMs), size = 13f)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(14f), Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                TransportButton(Ic.PREV, 64f, enabled = now.canPrev) { a.onPrev() }
                TransportButton(if (now.playing) Ic.PAUSE else Ic.PLAY, 80f, primary = true) { a.onPlayPause() }
                TransportButton(Ic.NEXT, 64f, enabled = now.canNext) { a.onNext() }
            }
            if (now.queue.isNotEmpty()) {
                Label("QUEUE / STATIONS FROM ${now.appName.uppercase()}", size = 12f)
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(now.queue.size) { i -> Row(Modifier.fillMaxWidth().clickable { a.onQueueItem(i) }.padding(vertical = scaledDp(6f))) { Text(now.queue[i], color = C.Text, fontSize = scaledSp(15f), fontFamily = Cond) } }
                }
            }
        }
    }
}

/** Tap position as a fraction of the width (for the seek bar). */
private fun Modifier.pointerTap(onTap: (Float) -> kotlin.Unit): Modifier =
    this.pointerInput(Unit) { detectTapGestures { o -> onTap((o.x / size.width).coerceIn(0f, 1f)) } }

@Composable
private fun ListRow(title: String, sub: String, trailing: @Composable () -> kotlin.Unit, image: String? = null, onClick: () -> kotlin.Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = scaledDp(7f), horizontal = scaledDp(4f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (image != null) { Thumb(null, image, title.take(1).uppercase(), 44f); Spacer(Modifier.width(scaledDp(10f))) }
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = scaledSp(17f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Label(sub, size = 12f)
        }
        trailing()
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(C.Border))
}

/** A Spotify track row with both PLAY and start-a-RADIO-on-this-song actions. */
@Composable
private fun SpTrackRow(it: SpItem, onPlay: () -> kotlin.Unit, onRadio: () -> kotlin.Unit) {
    ListRow(it.name, it.sub.ifBlank { it.kind }, {
        Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(6f)), verticalAlignment = Alignment.CenterVertically) {
            Button("RADIO", onRadio)
            Button("PLAY", onPlay)
        }
    }, image = it.image) { onPlay() }
}

@Composable
private fun SearchBar(value: String, onChange: (String) -> kotlin.Unit, hint: String, busy: Boolean, onGo: () -> kotlin.Unit, extra: @Composable () -> kotlin.Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
        val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        TextBox(value, onChange, hint, Modifier.weight(1f), onDone = onGo)
        Button(if (busy) "…" else "SEARCH") { kb?.hide(); focus.clearFocus(); onGo() }
        extra()
    }
}

// ---------------------------------------------------------------------------------------------- device radio
@Composable
private fun RadioTab(now: NowPlaying, radio: RadioUi, a: MediaActions, tw: za.lc79.dash.media.TwUi) {
    androidx.compose.runtime.DisposableEffect(Unit) { a.onTwShown(true); onDispose { a.onTwShown(false) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
        if (tw.available) FmTuner(tw, a)
        else Card(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
                Label("DEVICE RADIO (FM TUNER)", size = 14f, color = C.Text)
                Label(tw.status.ifBlank { "Connecting to the tuner…" }, size = 13f, color = C.Warn)
                Label(if (radio.tunerPkg != null) "Factory tuner app: ${radio.tunerPkg}" else "No tuner app found yet. Settings → Debug → RADIO PROBE.", size = 12f)
                if (radio.tunerPkg != null) Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) { Button("OPEN TUNER APP", a.onOpenRadio) }
            }
        }
        val tunerQueue = if (now.src == MediaSrc.RADIO) now.queue else emptyList()
        if (tunerQueue.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column {
                    Label("STATIONS FROM THE TUNER APP", size = 13f)
                    tunerQueue.forEachIndexed { i, n -> ListRow(n, "", { Button("TUNE") { a.onQueueItem(i) } }) { a.onQueueItem(i) } }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------- TuneIn
@Composable
private fun TuneInTab(t: TuneInUi, s: StreamUi, a: MediaActions) {
    var q by remember { mutableStateOf(t.query) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
        SearchBar(q, { q = it }, "Search TuneIn stations, e.g. Jacaranda, 947, Kfm", t.busy, { a.onTuneSearch(q) }) {
            if (t.results.isNotEmpty()) Button("CLEAR") { q = ""; a.onTuneClear() }
        }
        if (s.station != null) {
            Card(Modifier.fillMaxWidth(), padding = 6f) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.station.name, color = C.Text, fontSize = scaledSp(16f), fontFamily = Cond, maxLines = 1)
                        Label(when { s.error.isNotEmpty() -> s.error; s.loading -> "connecting…"; s.track.isNotBlank() -> s.track; s.playing -> "playing"; else -> "paused" }, size = 12f, color = if (s.error.isNotEmpty()) C.Warn else C.Dim)
                    }
                    Button("STOP", a.onStopStream)
                }
            }
        }
        if (t.message.isNotBlank()) Label(t.message, size = 13f, color = C.Warn)
        val list = if (t.results.isNotEmpty()) t.results else t.favourites
        Label(if (t.results.isNotEmpty()) "RESULTS" else if (t.favourites.isNotEmpty()) "FAVOURITES" else "SEARCH FOR A STATION, THEN TAP ★ TO KEEP IT HERE", size = 12f)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(list, key = { it.id }) { st ->
                val fav = t.favourites.any { it.id == st.id }
                ListRow(st.name, st.sub, {
                    Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(8f)), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (fav) "★" else "☆", color = if (fav) C.Red else C.Dim, fontSize = scaledSp(26f), modifier = Modifier.clickable { a.onToggleFav(st) }.padding(horizontal = scaledDp(8f)))
                        Button("PLAY") { a.onPlayStation(st) }
                    }
                }, image = st.image) { a.onPlayStation(st) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------- Spotify
@Composable
private fun SpotifyTab(sp: SpotifyUi, a: MediaActions) {
    var q by remember { mutableStateOf("") }
    var client by remember(sp.clientId) { mutableStateOf(sp.clientId) }
    var loginUrl by remember { mutableStateOf<String?>(null) }
    if (!sp.loggedIn) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Card(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
                    Label("CONNECT SPOTIFY (ONE-TIME SETUP)", size = 14f, color = C.Text)
                    Label("1. On a phone or PC open developer.spotify.com/dashboard and create an app (any name).", size = 13f)
                    Label("2. In the app settings add this Redirect URI exactly:  ${za.lc79.dash.media.SpotifyAuth.REDIRECT}", size = 13f)
                    Label("3. Under User Management add your own Spotify account email.", size = 13f)
                    Label("4. Copy the app's Client ID here. Playing needs Spotify Premium and the Spotify app on this radio.", size = 13f)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                        TextBox(client, { client = it }, "Client ID", Modifier.weight(1f))
                        Button("SAVE") { a.onSpClient(client) }
                        Button("LOG IN") { a.onSpClient(client); loginUrl = a.onSpLoginUrl() }
                    }
                    if (!sp.installed) Label("The Spotify app is not installed on this radio, so playback has nowhere to go.", size = 13f, color = C.Warn)
                    if (sp.message.isNotBlank()) Label(sp.message, size = 13f, color = C.Warn)
                }
            }
        }
    } else {
        var showDevices by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            SearchBar(q, { q = it }, "Search Spotify: songs, playlists, albums, artists", sp.busy, { a.onSpSearch(q) }) { Button("MY PLAYLISTS", a.onSpPlaylists) }
            Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(8f)), verticalAlignment = Alignment.CenterVertically) {
                Label("Logged in as ${sp.user.ifBlank { "Spotify" }}", size = 12f, modifier = Modifier.weight(1f))
                Button(if (sp.shuffleOn) "SHUFFLE: ON" else "SHUFFLE: OFF", a.onSpShuffle)
                Button(if (showDevices) "HIDE PLAYERS" else "PLAYERS") { showDevices = !showDevices; if (showDevices) a.onSpDevices() }
                Button("LOG OUT", a.onSpLogout)
            }
            if (sp.message.isNotBlank()) Label(sp.message, size = 13f, color = C.Warn)
            if (showDevices && sp.devices.isNotEmpty()) {
                Card(Modifier.fillMaxWidth(), padding = 6f) {
                    Column {
                        Label("PICK THE PLAYER THAT IS THIS RADIO", size = 12f)
                        sp.devices.forEach { d -> ListRow(d.name, d.type + if (d.name == sp.savedDevice) " · selected" else if (d.active) " · active" else "", { Button("USE") { a.onSpChoose(d) } }) { a.onSpChoose(d) } }
                    }
                }
            }
            val songs = sp.playlistTracks.isNotEmpty()
            val list = if (songs) sp.playlistTracks else if (sp.results.isNotEmpty()) sp.results else sp.playlists
            Label(if (songs) "SONGS · ${sp.playlistName.uppercase()}" else if (sp.results.isNotEmpty()) "SEARCH RESULTS" else if (sp.playlists.isNotEmpty()) "YOUR PLAYLISTS" else "SEARCH, OR TAP MY PLAYLISTS", size = 12f)
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(list.size) { i ->
                    val it = list[i]
                    if (it.kind == "track") SpTrackRow(it, onPlay = { if (songs) a.onSpPlaylistTrack(it) else a.onSpPlay(it) }, onRadio = { a.onSpRadio(it) })
                    else ListRow(it.name, it.sub.ifBlank { it.kind }, { Button("PLAY") { a.onSpPlay(it) } }, image = it.image) { a.onSpPlay(it) }
                }
            }
        }
    }
    loginUrl?.let { url -> SpotifyLogin(url, onRedirect = { u -> val done = a.onSpRedirect(u); if (done) loginUrl = null; done }, onClose = { loginUrl = null }, onBrowser = { a.onOpenUrl(url) }) }
}

/** Spotify's own login page inside the app (the radio may have no browser); closes itself when Spotify redirects back. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SpotifyLogin(url: String, onRedirect: (String) -> Boolean, onClose: () -> kotlin.Unit, onBrowser: () -> kotlin.Unit) {
    var status by remember { mutableStateOf("loading…") }
    val engine = remember {
        try { android.webkit.WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" } ?: "no WebView installed" } catch (e: Throwable) { "WebView: ${e.javaClass.simpleName}" }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(Modifier.fillMaxSize(0.96f).clip(RoundedCornerShape(12.dp)).background(C.Bg)) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Spotify login", color = C.Text, fontSize = 16.sp)
                    Text("$status · $engine", color = C.Dim, fontSize = 11.sp, maxLines = 2)
                }
                Text("OPEN IN BROWSER", color = C.Text, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.Red, RoundedCornerShape(50)).clickable { onBrowser() }.padding(horizontal = 16.dp, vertical = 6.dp))
                Spacer(Modifier.width(8.dp))
                Text("CANCEL", color = C.Text, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.Red, RoundedCornerShape(50)).clickable { onClose() }.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.WHITE)
                        settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                        settings.databaseEnabled = true; settings.useWideViewPort = true; settings.loadWithOverviewMode = true
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        // An ordinary mobile Chrome identity: the stock "; wv" WebView string makes some login pages render nothing.
                        settings.userAgentString = "Mozilla/5.0 (Linux; Android 10; Pixel 4) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onProgressChanged(view: WebView, p: Int) { if (p < 100) status = "loading $p%" }
                            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean { if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) status = "page error: ${m.message().take(80)}"; return true }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = onRedirect(request.url.toString())
                            override fun onPageFinished(view: WebView, u: String) { status = "loaded ${android.net.Uri.parse(u).host}" }
                            override fun onReceivedError(view: WebView, r: WebResourceRequest, e: android.webkit.WebResourceError) { if (r.isForMainFrame) status = "error: ${e.description} (${e.errorCode})" }
                            override fun onReceivedHttpError(view: WebView, r: WebResourceRequest, e: android.webkit.WebResourceResponse) { if (r.isForMainFrame) status = "HTTP ${e.statusCode}" }
                            override fun onReceivedSslError(view: WebView, h: android.webkit.SslErrorHandler, e: android.net.http.SslError) { h.cancel(); status = "certificate problem (check the radio's date/time): ${e.primaryError}" }
                        }
                        loadUrl(url)
                    }
                },
                onRelease = { it.stopLoading(); it.destroy() },
            )
        }
    }
}

private fun fmt(freq: Int, band: Int) = if (band == 2) "$freq kHz" else "%.1f".format(java.util.Locale.US, freq / 100.0)

/** The head unit's own tuner: tune, seek, band, and a scan that lists stations with their RDS names. */
@Composable
private fun FmTuner(tw: za.lc79.dash.media.TwUi, a: MediaActions) {
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                for ((i, n) in listOf("FM1", "FM2", "AM").withIndex()) Choice(n, tw.band == i) { a.onTwBand(i) }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Label(if (tw.searching) "SEARCHING…" else "signal ${tw.signal}", size = 12f)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                TransportButton(Ic.PREV, 52f) { a.onTwSeek(false) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Num(if (tw.freq > 0) fmt(tw.freq, tw.band) else "--", 54f)
                    Text(tw.ps.ifBlank { if (tw.freq > 0) (if (tw.band == 2) "AM" else "FM") else "tuning…" }, color = C.Text, fontSize = scaledSp(20f), fontFamily = Cond, maxLines = 1)
                }
                TransportButton(Ic.NEXT, 52f) { a.onTwSeek(true) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(8f)), verticalAlignment = Alignment.CenterVertically) {
                Button("STEP −") { a.onTwStep(false) }; Button("STEP +") { a.onTwStep(true) }
                Button(if (tw.scanning) "STOP SCAN" else "SCAN STATIONS") { if (tw.scanning) a.onTwStopScan() else a.onTwScan() }
                Button("AUTO-STORE") { a.onTwAuto() }
                Button("RADIO OFF") { a.onTwOff() }
                if (tw.scanNote.isNotBlank()) Label(tw.scanNote, size = 12f, color = C.Warn)
            }
            val list = if (tw.found.isNotEmpty()) tw.found else tw.presets
            if (list.isNotEmpty()) {
                Label(if (tw.found.isNotEmpty()) "STATIONS FOUND (TAP TO TUNE)" else "STORED PRESETS", size = 12f)
                list.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                        row.forEach { st ->
                            Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).border(1.dp, if (st.freq == tw.freq) C.Red else C.Border, RoundedCornerShape(8.dp)).clickable { a.onTwTune(st.freq) }.padding(horizontal = scaledDp(10f), vertical = scaledDp(8f)), verticalAlignment = Alignment.CenterVertically) {
                                Text(fmt(st.freq, st.band), color = C.Text, fontSize = scaledSp(18f), fontFamily = Cond)
                                Spacer(Modifier.width(scaledDp(10f)))
                                Text(st.name.ifBlank { "—" }, color = C.Dim, fontSize = scaledSp(15f), fontFamily = Cond, maxLines = 1)
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
