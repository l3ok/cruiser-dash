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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
 * Turn-by-turn strip between the Fuel and 2nd Battery cards. Shows the next manoeuvre, distance and ETA from the running
 * Google Maps navigation; slims down to a single button row when no navigation is running. Tap it for details.
 */
@Composable
fun NavStrip(nav: NavInfo, access: Boolean, actions: NavActions, modifier: Modifier, connected: Boolean = true, onOpen: () -> kotlin.Unit) {
    if (nav.active) {
        Card(modifier.clickable { onOpen() }, padding = 10f) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    nav.arrow?.let {
                        Image(it.asImageBitmap(), "next manoeuvre", Modifier.size(scaledDp(52f)), colorFilter = ColorFilter.tint(C.Text))
                        Spacer(Modifier.width(scaledDp(12f)))
                    }
                    if (nav.distance.isNotEmpty()) {
                        Num(nav.distance, 38f, C.Text)
                        Spacer(Modifier.width(scaledDp(14f)))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            nav.instruction.ifEmpty { "Navigating" }, color = C.Text, fontSize = scaledSp(20f), fontFamily = Cond,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        val line = listOf(if (nav.eta.isNotEmpty()) "ETA ${nav.eta}" else "", nav.remaining).filter { it.isNotEmpty() }.joinToString("   ·   ")
                        if (line.isNotEmpty()) Label(line, size = 13f)
                    }
                }
            }
        }
    } else {
        Card(modifier, padding = 10f) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label("NAVIGATION", size = 14f)
                        Label(if (!access) "needs access" else if (!connected) "reconnecting…" else "no route running", size = 13f, color = if (access && !connected) C.Warn else C.Dim)
                    }
                    if (!access) { Button("ALLOW") { actions.onAllow() }; Spacer(Modifier.width(scaledDp(8f))) }
                    Button("OPEN MAPS") { actions.onOpenMaps() }
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("DESTINATIONS") { onOpen() }
                }
            }
        }
    }
}

/** Status of the Google Maps link, what was parsed, and the raw notification text (so the parser can be corrected). */
@Composable
fun NavScreen(nav: NavInfo, access: Boolean, log: EventLog, a: NavActions, connected: Boolean = true, onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            val version by log.version.collectAsState()
            val lines = remember(version) { log.lines() }
            val list = rememberLazyListState()
            var msg by remember { mutableStateOf("") }
            LaunchedEffect(version) { if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("GOOGLE MAPS NAVIGATION", size = 18f, color = C.Text)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        Button("OPEN MAPS") { a.onOpenMaps() }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button("EXPORT") { msg = a.onExport()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button("CLOSE", onClose)
                    }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("NOTIFICATION ACCESS  ", size = 13f)
                            Label(if (access) "GRANTED" else "NOT GRANTED", size = 13f, color = if (access) C.Ok else C.Warn)
                            Spacer(Modifier.width(scaledDp(12f)))
                            if (!access) Button("ALLOW") { a.onAllow() }
                            Spacer(Modifier.width(scaledDp(12f)))
                            Label("LISTENER  ", size = 13f)
                            Label(if (connected) "CONNECTED" else "NOT CONNECTED", size = 13f, color = if (connected) C.Ok else C.Warn)
                            if (access && !connected) { Spacer(Modifier.width(scaledDp(8f))); Button("REBIND") { a.onRebind() } }
                        }
                        Label(
                            if (nav.active) "Maps navigation seen: next '${nav.instruction}' in ${nav.distance.ifEmpty { "?" }}, ETA ${nav.eta.ifEmpty { "?" }}, remaining ${nav.remaining.ifEmpty { "?" }}"
                            else if (access) "No Maps navigation notification seen. Start a route in Google Maps on this radio."
                            else "Allow notification access, then start a route in Google Maps on this radio.",
                            size = 13f, color = C.Text,
                        )
                        if (access && !connected) Label("Granted but not running: tap REBIND. If it stays NOT CONNECTED, switch the access off and on again in the radio's Notification access list.", size = 12f, color = C.Warn)
                        Label("The app only reads Google Maps' running navigation notification. Nothing is stored except the text below, and nothing is sent anywhere.", size = 11f)
                        if (msg.isNotEmpty()) Label(msg, size = 12f, color = C.Ok)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(scaledDp(8f))).background(C.Card).padding(scaledDp(8f))) {
                    LazyColumn(state = list) {
                        items(lines) { Text(it, fontSize = scaledSp(11f), fontFamily = FontFamily.Monospace, color = C.Text) }
                    }
                }
            }
        }
    }
}
