package za.lc79.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import za.lc79.dash.media.ExportGroup
import za.lc79.dash.media.ExportItem
import za.lc79.dash.media.ExportUi

class ExportActions(
    val onLoad: () -> kotlin.Unit = {},
    val onExport: (Set<String>, Boolean) -> kotlin.Unit = { _, _ -> },
    val onStop: () -> kotlin.Unit = {},
)

internal fun sizeText(bytes: Long) = if (bytes >= 1_000_000) String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0) else "${(bytes + 1023) / 1024} KB"

private enum class Show(val label: String) { LIKELY("LIKELY USEFUL"), APPS("ALL APPS"), FILES("SYSTEM FILES"), PICKED("SELECTED") }

/** Tick what to send to Drive. Nothing is selected to begin with. */
@Composable
fun ExportScreen(ui: ExportUi, a: ExportActions, onClose: () -> kotlin.Unit) {
    var picked by remember { mutableStateOf(setOf<String>()) }
    var report by remember { mutableStateOf(true) }
    var show by remember { mutableStateOf(Show.LIKELY) }
    var search by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { a.onLoad() }
    val visible = ui.items.filter { i ->
        if (search.isNotBlank()) i.label.contains(search.trim(), true) || i.sub.contains(search.trim(), true)
        else when (show) { Show.LIKELY -> i.likely; Show.APPS -> i.group == ExportGroup.APP; Show.FILES -> i.group == ExportGroup.FILE; Show.PICKED -> i.id in picked }
    }
    val total = ui.items.filter { it.id in picked }.sumOf { it.size }
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    Label("EXPORT SYSTEM FILES", size = 16f, color = C.Text)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(scaledDp(8f), Alignment.End)) {
                        if (ui.running) Button("STOP", a.onStop)
                        else Button("EXPORT SELECTED (${picked.size} · ${sizeText(total)})") { a.onExport(picked, report) }
                        Button("CLOSE", onClose)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    for (s in Show.entries) Choice(s.label, search.isBlank() && show == s) { show = s; search = "" }
                    TextBox(search, { search = it }, "search all", Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    Toggle("BOOT / SYSTEM REPORT", report) { report = it }
                    Button("SELECT ALL SHOWN (${visible.size})") { picked = picked + visible.map { it.id } }
                    Button("CLEAR") { picked = emptySet() }
                }
                if (ui.message.isNotEmpty()) Label(ui.message, size = 12f, color = C.Warn)
                if (ui.loading) Label("Listing files…", size = 13f)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(scaledDp(4f))) {
                    items(visible, key = { it.id }) { item -> ExportRow(item, item.id in picked) { picked = if (item.id in picked) picked - item.id else picked + item.id } }
                }
                Label("Large selections take a while and use mobile data. Exports stop if the radio is switched off.", size = 11f)
            }
        }
    }
}

@Composable
private fun ExportRow(item: ExportItem, on: Boolean, onToggle: () -> kotlin.Unit) {
    val shape = RoundedCornerShape(scaledDp(8f))
    Row(
        Modifier.fillMaxWidth().clip(shape).background(C.Card).border(1.dp, if (on) C.Red else C.Border, shape).clickable { onToggle() }.padding(scaledDp(9f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(scaledDp(22f)).clip(RoundedCornerShape(scaledDp(5f))).background(if (on) C.Red else C.Track), contentAlignment = Alignment.Center) {
            if (on) Text("✓", color = C.Text, fontSize = scaledSp(14f))
        }
        Spacer(Modifier.width(scaledDp(10f)))
        Column(Modifier.weight(1f)) {
            Text(item.label, color = C.Text, fontSize = scaledSp(15f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.sub, color = C.Dim, fontSize = scaledSp(11f), fontFamily = Cond, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Label(sizeText(item.size), size = 13f)
    }
}
