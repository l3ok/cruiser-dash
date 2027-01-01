package za.lc79.dash.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import za.lc79.dash.nav.NavInfo
import za.lc79.dash.wifi.EventLog

class NavActions(
    val onOpenMaps: () -> kotlin.Unit = {},
    val onAllow: () -> kotlin.Unit = {},
    val onExport: () -> String? = { null },
    val onRebind: () -> kotlin.Unit = {},
)

/**
 * Navigation card at the top of the left column: the next manoeuvre from the running Google Maps navigation, or one-tap
 * favourites when no route runs, plus the holiday trip's next stop. Tap the text for the destinations screen.
 */
@Composable
fun NavStrip(
    nav: NavInfo, access: Boolean, actions: NavActions, modifier: Modifier, connected: Boolean = true,
    places: za.lc79.dash.nav.PlacesUi = za.lc79.dash.nav.PlacesUi(), pa: PlacesActions = PlacesActions(), onOpen: () -> kotlin.Unit,
) {
    val nextStop = places.trip?.places?.getOrNull(places.tripNext)
    Card(modifier, padding = 0f) {
        Contours()
        Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Row(Modifier.fillMaxWidth().weight(1f).clickable { onOpen() }, verticalAlignment = Alignment.CenterVertically) {
                if (nav.active) {
                    nav.arrow?.let {
                        Box(Modifier.heightIn(max = scaledDp(105f)).fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true).key(on = true, shape = RoundedCornerShape(scaledDp(24f))), contentAlignment = Alignment.Center) {
                            Image(it.asImageBitmap(), "next manoeuvre", Modifier.fillMaxSize(0.7f), colorFilter = ColorFilter.tint(C.OnRed))
                        }
                        Spacer(Modifier.width(scaledDp(16f)))
                    }
                    Column(Modifier.weight(1f).fit(wrap = true), verticalArrangement = Arrangement.spacedBy(scaledDp(2f))) {
                        if (nav.distance.isNotEmpty()) {
                            val m = Regex("""^([\d.,\s]+)\s*(\D+)$""").find(nav.distance.trim())      // "400 m" > big number, small unit
                            if (m != null) Reading(m.groupValues[1].trim(), m.groupValues[2].trim(), 45f) else Num(nav.distance, 45f, C.Text, Modifier.fit())
                        }
                        Text(nav.instruction.ifEmpty { "Navigating" }, color = C.Text, fontSize = scaledSp(18f), fontFamily = Cond, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val line = listOf(places.dest?.place?.name.orEmpty(), if (nav.eta.isNotEmpty()) "Arrive ${nav.eta}" else "", nav.remaining).filter { it.isNotEmpty() }.joinToString("  ·  ")
                        if (line.isNotEmpty()) Label(line, size = 12.6f)
                    }
                } else {
                    Box(Modifier.heightIn(max = scaledDp(72f)).fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true).key(shape = RoundedCornerShape(scaledDp(18f))), contentAlignment = Alignment.Center) { LineIcon(Icon.ROUTE, C.Text, 34f) }
                    Spacer(Modifier.width(scaledDp(14f)))
                    Column(Modifier.weight(1f).fit(wrap = true)) {
                        Text("Navigation", color = C.Text, fontSize = scaledSp(18f), fontFamily = Cond)
                        Label(
                            if (!access) "Needs notification access to show directions" else if (!connected) "Reconnecting…" else if (places.favourites.isEmpty()) "No route running" else "No route running, tap a favourite to go",
                            size = 12.6f, color = if (!access || !connected) C.Warn else C.Dim,
                        )
                    }
                    if (!access) Button("Allow") { actions.onAllow() }
                }
            }
            if (!nav.active && places.favourites.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(7f))) {
                    for (p in places.favourites.take(4)) Chip(p.name, Modifier.weight(1f)) { pa.onGoFavourite(p) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(7f))) {
                val h = if (nav.active) 41f else 38f
                if (nextStop != null) Chip("Next: ${nextStop.name}", Modifier.weight(1.3f), height = h) { pa.onNextStop() }
                Chip("Maps", Modifier.weight(0.8f), height = h) { actions.onOpenMaps() }
                Chip("Destinations", Modifier.weight(1.2f), height = h) { onOpen() }
            }
        }
    }
}

/** Faint map contour lines behind the navigation card. */
@Composable
private fun Contours() {
    androidx.compose.foundation.layout.Spacer(Modifier.fillMaxSize().drawWithCache {
        val sx = size.width / 493f; val sy = size.height / 217f
        val lines = Path()
        for (k in -4 until 6) lines.apply {
            moveTo((-20 - k * 6) * sx, (150 - k * 19) * sy)
            cubicTo(90 * sx, (60 - k * 17) * sy, 170 * sx, (190 - k * 22) * sy, 280 * sx, (110 - k * 16) * sy)
            cubicTo(390 * sx, (30 - k * 10) * sy, 430 * sx, (40 - k * 12) * sy, 520 * sx, (90 - k * 18) * sy)
        }
        onDrawBehind { drawPath(lines, C.Text.copy(alpha = if (C.day) 0.07f else 0.06f), style = Stroke(1.5f)) }
    })
}

/** Status of the Google Maps link, what was parsed, and the raw notification text (so the parser can be corrected). */
@Composable
fun NavScreen(nav: NavInfo, access: Boolean, log: EventLog, a: NavActions, connected: Boolean = true, onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().screenBg()) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            val version by log.version.collectAsState()
            val lines = remember(version) { log.lines() }
            val list = rememberLazyListState()
            var msg by remember { mutableStateOf("") }
            LaunchedEffect(version) { if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Google Maps navigation", size = 18f, color = C.Text)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        Button("Open Maps") { a.onOpenMaps() }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button("Export") { msg = a.onExport()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button("Close", onClose)
                    }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("Notification access  ", size = 13f)
                            Label(if (access) "Granted" else "Not granted", size = 13f, color = if (access) C.Ok else C.Warn)
                            Spacer(Modifier.width(scaledDp(12f)))
                            if (!access) Button("Allow") { a.onAllow() }
                            Spacer(Modifier.width(scaledDp(12f)))
                            Label("Listener  ", size = 13f)
                            Label(if (connected) "Connected" else "Not connected", size = 13f, color = if (connected) C.Ok else C.Warn)
                            if (access && !connected) { Spacer(Modifier.width(scaledDp(8f))); Button("Rebind") { a.onRebind() } }
                        }
                        Label(
                            if (nav.active) "Maps navigation seen: next '${nav.instruction}' in ${nav.distance.ifEmpty { "?" }}, ETA ${nav.eta.ifEmpty { "?" }}, remaining ${nav.remaining.ifEmpty { "?" }}"
                            else if (access) "No Maps navigation notification seen. Start a route in Google Maps on this radio."
                            else "Allow notification access, then start a route in Google Maps on this radio.",
                            size = 13f, color = C.Text,
                        )
                        if (access && !connected) Label("Granted but not running: tap Rebind. If it stays Not connected, switch the access off and on again in the radio's Notification access list.", size = 12f, color = C.Warn)
                        Label("The app only reads Google Maps' running navigation notification. Nothing is stored except the text below, and nothing is sent anywhere.", size = 11f)
                        if (msg.isNotEmpty()) Label(msg, size = 12f, color = C.Ok)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().well().padding(scaledDp(8f))) {
                    LazyColumn(state = list) {
                        items(lines) { Text(it, fontSize = scaledSp(11f), fontFamily = FontFamily.Monospace, color = C.Text) }
                    }
                }
            }
        }
    }
}
