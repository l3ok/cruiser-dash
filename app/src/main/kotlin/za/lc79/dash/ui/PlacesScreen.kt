package za.lc79.dash.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import za.lc79.dash.nav.ArrivalPrompt
import za.lc79.dash.nav.Kind
import za.lc79.dash.nav.Place
import za.lc79.dash.nav.PlacesUi

class PlacesActions(
    val onGoFavourite: (Place) -> kotlin.Unit = {},
    val onGoTrip: (Int) -> kotlin.Unit = {},
    val onNextStop: () -> kotlin.Unit = {},
    val onSync: () -> kotlin.Unit = {},
        val onSelectTrip: (String) -> kotlin.Unit = {},
    val onRestart: () -> kotlin.Unit = {},
    val onCancelRoute: () -> kotlin.Unit = {},
    val onPromptRoute: () -> kotlin.Unit = {},
    val onPromptSkip: () -> kotlin.Unit = {},
    val onPromptDismiss: () -> kotlin.Unit = {},
)

@Composable
private fun PlaceRow(badge: String, title: String, sub: String, state: Int, action: String, onClick: () -> kotlin.Unit) {
    // state: 0 normal, 1 next (highlighted), 2 done (dim)
    val shape = RoundedCornerShape(scaledDp(8f))
    Row(
        Modifier.fillMaxWidth().padding(vertical = scaledDp(3f)).listRow(state == 1)
            .clickable { onClick() }.padding(horizontal = scaledDp(10f), vertical = scaledDp(7f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (badge.isNotEmpty()) {
            Text(badge, color = if (state == 2) C.Dim else C.Text, fontSize = scaledSp(16f), fontFamily = Cond, modifier = Modifier.width(scaledDp(26f)))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (state == 2) C.Dim else C.Text, fontSize = scaledSp(17f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Label(sub, size = 11f)
        }
        Text(action, color = if (state == 1) C.OnRed else if (state == 2) C.Dim else C.Text, fontSize = scaledSp(13f), fontFamily = Cond,
            modifier = Modifier.key(on = state == 1)
                .padding(horizontal = scaledDp(14f), vertical = scaledDp(5f)))
    }
}

/** Favourites (left) and the holiday route (right), both synced from Google Drive; tap one to start Google Maps navigation. */
@Composable
fun PlacesScreen(ui: PlacesUi, a: PlacesActions, onOpenMaps: () -> kotlin.Unit, onLog: (() -> kotlin.Unit)?, onSettings: () -> kotlin.Unit, onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().screenBg()) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            var picking by remember { mutableStateOf(false) }
            var confirmRestart by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Navigation", size = 18f, color = C.Text)
                    Spacer(Modifier.width(scaledDp(14f)))
                    val d = ui.dest
                    if (d != null) {
                        Label("heading to ${d.place.name}", Modifier.weight(1f), size = 13f, color = C.Ok)
                        Button("Cancel route") { a.onCancelRoute() }
                        Spacer(Modifier.width(scaledDp(8f)))
                    } else Spacer(Modifier.weight(1f))
                    Button("Open Maps", onOpenMaps)
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button(if (ui.syncing) "Syncing…" else "Sync") { a.onSync() }
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("Folders", onSettings)
                    Spacer(Modifier.width(scaledDp(8f)))
                    if (onLog != null) { Button("Log", onLog); Spacer(Modifier.width(scaledDp(8f))) }
                    Button("Close", onClose)
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                    // ---------------------------------------------------------------- favourites
                    Card(Modifier.weight(1f).fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            Label("Favourites", size = 15f, color = C.Text)
                            Label(
                                ui.favStatus.ifEmpty { "not synced yet: Folders > Sign in" }, size = 11f,
                                color = if (ui.favStatus.startsWith("sync failed") || ui.favStatus.startsWith("file")) C.Warn else C.Dim,
                            )
                            Spacer(Modifier.padding(scaledDp(3f)))
                            if (ui.favourites.isEmpty()) Label("No places yet.", size = 13f)
                            LazyColumn(Modifier.weight(1f)) {
                                itemsIndexed(ui.favourites) { _, p ->
                                    PlaceRow("", p.name, p.coords, if (ui.dest?.place == p) 1 else 0, "Go") { a.onGoFavourite(p) }
                                }
                            }
                        }
                    }
                    // ---------------------------------------------------------------- trip
                    Card(Modifier.weight(1f).fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            val h = ui.trip
                            Label("Trip", size = 15f, color = C.Text)
                            Label(
                                ui.tripStatus.ifEmpty { "not synced yet: Folders > Sign in" }, size = 11f,
                                color = if (ui.tripStatus.startsWith("sync failed") || ui.tripStatus.startsWith("no places") || ui.tripStatus.startsWith("folder")) C.Warn else C.Dim,
                            )
                            // drop-down of every file in the trips folder
                            val shape = RoundedCornerShape(scaledDp(8f))
                            Row(
                                Modifier.padding(top = scaledDp(6f)).fillMaxWidth().listRow(picking)
                                    .clickable(enabled = ui.trips.isNotEmpty()) { picking = !picking }.padding(horizontal = scaledDp(12f), vertical = scaledDp(9f)),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(h?.name ?: "no trip files", Modifier.weight(1f), color = if (h == null) C.Dim else C.Text, fontSize = scaledSp(18f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val tri = C.Text
                                androidx.compose.foundation.Canvas(Modifier.size(scaledDp(12f))) {
                                    val p = androidx.compose.ui.graphics.Path().apply {
                                        if (picking) { moveTo(0f, size.height); lineTo(size.width, size.height); lineTo(size.width / 2, 0f) }
                                        else { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height) }
                                        close()
                                    }
                                    drawPath(p, tri)
                                }
                            }
                            if (picking) {
                                LazyColumn(Modifier.weight(1f).padding(top = scaledDp(4f))) {
                                    itemsIndexed(ui.trips) { _, l ->
                                        val doneN = if (l.name == ui.tripName) ui.tripNext else -1
                                        PlaceRow("", l.name, "${l.places.size} stops", if (l.name == ui.tripName) 1 else 0, "Open") { a.onSelectTrip(l.name); picking = false }
                                    }
                                }
                            } else if (h == null) Label("No trip loaded.", Modifier.padding(top = scaledDp(8f)), size = 13f) else {
                                val done = ui.tripNext.coerceAtMost(h.places.size)
                                Row(Modifier.padding(vertical = scaledDp(5f)), verticalAlignment = Alignment.CenterVertically) {
                                    Label(if (done >= h.places.size) "all ${h.places.size} stops done" else "stop ${done + 1} of ${h.places.size}", Modifier.weight(1f), size = 13f, color = C.Text)
                                    if (done < h.places.size) { Button("Next stop") { a.onNextStop() }; Spacer(Modifier.width(scaledDp(8f))) }
                                    if (done > 0) Button(if (confirmRestart) "Tap again" else "Restart") {
                                        if (confirmRestart) { a.onRestart(); confirmRestart = false } else confirmRestart = true
                                    }
                                }
                                LazyColumn(Modifier.weight(1f)) {
                                    itemsIndexed(h.places) { i, p ->
                                        val st = if (i < done) 2 else if (i == done) 1 else 0
                                        PlaceRow("${i + 1}", p.name, if (st == 2) "visited" else p.coords, st, "Go") { a.onGoTrip(i) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Big(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> kotlin.Unit) {
    Text(
        text, color = if (primary) C.OnRed else C.Text, fontSize = scaledSp(18f), fontFamily = Cond, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.key(on = primary)
            .clickable { onClick() }.padding(horizontal = scaledDp(20f), vertical = scaledDp(11f)),
    )
}

/** Pops up over any screen when a destination is reached; for a holiday route it offers the next waypoint. */
@Composable
fun ArrivalPrompt(p: ArrivalPrompt?, a: PlacesActions) {
    if (p == null) return
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            Box(
                Modifier.fillMaxWidth(0.78f).clip(RoundedCornerShape(scaledDp(22f))).background(C.CardFill)
                    .border(1.dp, C.CardEdge, RoundedCornerShape(scaledDp(22f))).padding(scaledDp(22f)),
            ) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    Label("You have arrived", size = 16f, color = C.RedText)
                    Num(p.arrived.name, 40f, C.Text)
                    when {
                        p.kind == Kind.TRIP && p.next != null -> {
                            Label("Next stop ${p.nextIndex + 1} of ${p.total}  ·  ${p.listName}", size = 14f)
                            Num(p.next.name, 30f, C.Text)
                            Spacer(Modifier.padding(scaledDp(4f)))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(scaledDp(10f))) {
                                Big("Route to next", true, Modifier.weight(1.3f)) { a.onPromptRoute() }
                                if (p.canSkip) Big("Skip it", false, Modifier.weight(1f)) { a.onPromptSkip() }
                                Big("Not now", false, Modifier.weight(1f)) { a.onPromptDismiss() }
                            }
                        }
                        p.kind == Kind.TRIP -> {
                            Label("That was the last stop of ${p.listName}.", size = 14f)
                            Big("Done", true) { a.onPromptDismiss() }
                        }
                        else -> Big("OK", true) { a.onPromptDismiss() }
                    }
                }
            }
        }
    }
}
