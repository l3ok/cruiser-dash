package za.lc79.dash.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.util.Locale
import za.lc79.dash.data.EngineState
import za.lc79.dash.data.ObdLog

/** Diagnostics: raw ELM327 traffic, supported PIDs, rpm/speed ratio, a command box and export. Open with long-press on the logo or tap the OBD dot. */
@Composable
fun LogScreen(
    log: ObdLog, e: EngineState?, onSend: (String) -> kotlin.Unit,
    onExport: () -> String?, onClose: () -> kotlin.Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            val version by log.version.collectAsState()
            val info by log.info.collectAsState()
            val scanStatus by log.scanStatus.collectAsState()
            val victron by log.victron.collectAsState()
            val lines = remember(version) { log.lines() }
            val listState = rememberLazyListState()
            var cmd by remember { mutableStateOf("") }
            var msg by remember { mutableStateOf("") }
            LaunchedEffect(lines.size, version) { if (lines.isNotEmpty()) listState.scrollToItem(lines.size - 1) }

            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("OBD LOG", size = 16f, color = C.Text)
                    Spacer(Modifier.width(scaledDp(16f)))
                    val ratio = if (e?.rpm != null && (e.speedKmh ?: 0) >= 10) String.format(Locale.US, "%.1f", e.rpm / e.speedKmh!!.toDouble()) else "--"
                    Label("RPM/KMH RATIO $ratio   GEAR ${e?.gear ?: "--"}", size = 13f)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        Button("EXPORT") { msg = onExport()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                        Spacer(Modifier.width(scaledDp(10f)))
                        Button("CLOSE", onClose)
                    }
                }
                Text(info, color = C.Dim, fontSize = scaledSp(11f), fontFamily = FontFamily.Monospace)
                Text(victron, color = C.Dim, fontSize = scaledSp(10f), fontFamily = FontFamily.Monospace, maxLines = 4)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button("SCAN 21") { onSend("!SCAN21") }
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("SCAN 22") { onSend("!SCAN22") }
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("SCAN F4/F5") { onSend("!SCANF4") }
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("CAN SNIFF") { onSend("!SNIFF") }
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("STOP") { onSend("!STOP") }
                    Spacer(Modifier.width(scaledDp(12f)))
                    Label(scanStatus.ifEmpty { "Scans: hold steady idle, scan; rev to ~2500 in neutral, scan again for a DIFF" }, size = 11f, color = C.Warn)
                }
                if (msg.isNotEmpty()) Label(msg, size = 12f, color = C.Ok)
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(scaledDp(8f))).background(C.Card).padding(scaledDp(8f))) {
                    LazyColumn(state = listState) {
                        items(lines) { l ->
                            Text(
                                l, fontSize = scaledSp(11f), fontFamily = FontFamily.Monospace,
                                color = if (l.contains(" > ")) C.Red else if (l.contains(" ! ")) C.Warn else C.Text,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(scaledDp(8f))).border(1.dp, C.Border, RoundedCornerShape(scaledDp(8f)))
                            .padding(horizontal = scaledDp(10f), vertical = scaledDp(8f)),
                    ) {
                        if (cmd.isEmpty()) Text("Raw command, e.g. ATDPN or 0105", color = C.Dim, fontSize = scaledSp(13f), fontFamily = FontFamily.Monospace)
                        BasicTextField(
                            cmd, { cmd = it }, singleLine = true,
                            textStyle = TextStyle(color = C.Text, fontSize = scaledSp(13f), fontFamily = FontFamily.Monospace),
                            cursorBrush = SolidColor(C.Red),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { onSend(cmd); cmd = "" }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(scaledDp(10f)))
                    Button("SEND") { onSend(cmd); cmd = "" }
                }
            }
        }
    }
}

@Composable
internal fun Button(text: String, onClick: () -> kotlin.Unit) {
    Text(
        text, color = C.Text, fontSize = scaledSp(13f), fontFamily = Cond,
        modifier = Modifier.clip(RoundedCornerShape(50)).border(BorderStroke(1.dp, C.Red), RoundedCornerShape(50))
            .clickable { onClick() }.padding(horizontal = scaledDp(16f), vertical = scaledDp(6f)),
    )
}
