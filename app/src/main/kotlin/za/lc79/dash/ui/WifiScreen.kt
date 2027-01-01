package za.lc79.dash.ui

import android.os.SystemClock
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import za.lc79.dash.wifi.EventLog
import za.lc79.dash.wifi.NearbyNet
import za.lc79.dash.wifi.WifiConfig
import za.lc79.dash.wifi.WifiNet
import za.lc79.dash.wifi.WifiPhase
import za.lc79.dash.wifi.WifiUi

class WifiActions(
    val onSave: (WifiConfig) -> kotlin.Unit = {},
    val onConnect: () -> kotlin.Unit = {},
    val onScan: () -> kotlin.Unit = {},
    val onExport: () -> String? = { null },
    val onOverlay: () -> kotlin.Unit = {},
    val onOpenPicker: () -> kotlin.Unit = {},
)

fun phaseColor(p: WifiPhase): Color = when (p) {
    WifiPhase.CONNECTED -> C.Ok
    WifiPhase.CONNECTING, WifiPhase.DISCONNECTED_VISIBLE -> C.Warn
    WifiPhase.DISCONNECTED_HIDDEN, WifiPhase.DISCONNECTED -> C.Danger
    WifiPhase.OFF, WifiPhase.NOT_CONFIGURED -> C.Dim
}

private fun phaseText(p: WifiPhase) = when (p) {
    WifiPhase.CONNECTED -> "Connected"
    WifiPhase.CONNECTING -> "Connecting"
    WifiPhase.DISCONNECTED_VISIBLE -> "Down · hotspot visible"
    WifiPhase.DISCONNECTED_HIDDEN -> "Down · hotspot not visible"
    WifiPhase.DISCONNECTED -> "Down"
    WifiPhase.OFF -> "Wi-Fi off"
    WifiPhase.NOT_CONFIGURED -> "Not set up"
}

/** Hotspot set-up, live status and the drop timeline. Opened by tapping the WIFI dot in the header. */
@Composable
fun WifiScreen(ui: WifiUi, cfg: WifiConfig, log: EventLog, a: WifiActions, nearby: List<NearbyNet> = emptyList(), pickerOpen: Boolean = false, debug: Boolean = false, onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().screenBg()) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            var ssid by remember { mutableStateOf("") }
            var pass by remember { mutableStateOf("") }
            var showPass by remember { mutableStateOf(false) }
            var picker by remember { mutableStateOf(pickerOpen) }
            var msg by remember { mutableStateOf("") }
            val version by log.version.collectAsState()
            val lines = remember(version) { log.lines() }
            val list = rememberLazyListState()
            LaunchedEffect(version) { if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }

            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Wi-Fi", size = 16f, color = C.Text)
                    Spacer(Modifier.width(scaledDp(12f)))
                    Pill(phaseText(ui.phase), phaseColor(ui.phase))
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        Button("Connect now") { a.onConnect(); msg = "Trying to join..." }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button("Scan") { a.onScan() }
                        Spacer(Modifier.width(scaledDp(8f)))
                        if (debug) { Button("Export") { msg = a.onExport()?.let { "Saved Downloads/$it" } ?: "Export failed" }; Spacer(Modifier.width(scaledDp(8f))) }
                        Button("Close", onClose)
                    }
                }
                val up = if (ui.connectedSinceMs > 0) (SystemClock.elapsedRealtime() - ui.connectedSinceMs) / 1000 else null
                Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    Stat("Network", ui.ssid.ifEmpty { "--" }, Modifier.weight(1.6f))
                    Stat("Signal", ui.rssi?.let { "$it dBm" } ?: "--", Modifier.weight(1f))
                    Stat("Band", ui.freqMhz?.let { if (it > 4000) "5 GHz" else "2.4 GHz" } ?: "--", Modifier.weight(1f))
                    Stat("Link", ui.linkMbps?.let { "$it Mbps" } ?: "--", Modifier.weight(1f))
                    Stat("Internet", when (ui.internetOk) { true -> "OK"; false -> "No"; null -> "--" }, Modifier.weight(0.8f))
                    Stat("Drops", ui.drops.toString(), Modifier.weight(0.7f))
                    Stat("Up for", up?.let { "${it / 60}:${"%02d".format(it % 60)}" } ?: "--", Modifier.weight(0.8f))
                }
                if (ui.lastCause.isNotEmpty() || ui.note.isNotEmpty()) {
                    Label(
                        listOf(ui.note, if (ui.lastCause.isNotEmpty()) "last drop: ${ui.lastCause}" else "").filter { it.isNotEmpty() }.joinToString("   ·   "),
                        size = 12f, color = C.Warn,
                    )
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                        Label("Saved networks · the highest one in range is used; a connected phone's own hotspot goes first", size = 11f)
                        PriorityList(cfg.networks, { it.ssid }, { n -> if (ui.phase == WifiPhase.CONNECTED && ui.ssid == n.ssid) "connected" else if (nearby.any { it.ssid == n.ssid }) "in range" else "not seen" },
                            { n -> ui.phase == WifiPhase.CONNECTED && ui.ssid == n.ssid }, { a.onSave(cfg.copy(networks = it)) }) { n ->
                            Button("Edit") { ssid = n.ssid; pass = n.password; picker = false }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextBox(ssid, { ssid = it }, "add a network: pick it or type the name", Modifier.weight(1f))
                            Spacer(Modifier.width(scaledDp(8f)))
                            Button(if (picker) "Hide list" else "Pick (${nearby.size})") { picker = !picker; if (picker) a.onOpenPicker() }
                            Spacer(Modifier.width(scaledDp(8f)))
                            TextBox(pass, { pass = it }, "password", Modifier.weight(1f), password = !showPass)
                            Spacer(Modifier.width(scaledDp(8f)))
                            Button(if (showPass) "Hide" else "Show") { showPass = !showPass }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Button("Save") {
                                val n = WifiNet(ssid.trim(), pass)
                                if (n.ssid.isEmpty() || n.password.isEmpty()) msg = "Enter both a name and a password." else {
                                    val known = cfg.networks.any { it.ssid == n.ssid }
                                    a.onSave(cfg.copy(networks = if (known) cfg.networks.map { if (it.ssid == n.ssid) n else it } else cfg.networks + n))
                                    msg = "Saved '${n.ssid}'. Connecting…"; ssid = ""; pass = ""; a.onConnect()
                                }
                            }
                        }
                        if (picker) {
                            Box(Modifier.fillMaxWidth().height(scaledDp(132f)).well()) {
                                if (nearby.isEmpty()) {
                                    Label("No networks found yet. Wake the hotspot on the phone (Settings > Personal Hotspot), then tap Scan. You can also type the name.", Modifier.padding(scaledDp(10f)), size = 12f, color = C.Warn)
                                } else {
                                    LazyColumn {
                                        items(nearby) { n ->
                                            Row(
                                                Modifier.fillMaxWidth().clickable { ssid = n.ssid; picker = false }
                                                    .background(if (n.ssid == ssid) C.Red.copy(alpha = 0.25f) else Color.Transparent)
                                                    .padding(horizontal = scaledDp(12f), vertical = scaledDp(7f)),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(n.ssid, color = C.Text, fontSize = scaledSp(15f), fontFamily = Cond, modifier = Modifier.weight(1f))
                                                Label((if (n.rssi > -127) "${n.rssi} dBm" else "") + (if (n.freqMhz > 0) "  ·  " + (if (n.freqMhz > 4000) "5 GHz" else "2.4 GHz") else ""), size = 11f)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Toggle("Auto-connect", cfg.autoConnect) { a.onSave(cfg.copy(autoConnect = it)) }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Toggle("Keep radio awake", cfg.keepAwake) { a.onSave(cfg.copy(keepAwake = it)) }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Toggle("Internet check", cfg.probe) { a.onSave(cfg.copy(probe = it)) }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Toggle("Open dashboard at start", cfg.showAtBoot) { a.onSave(cfg.copy(showAtBoot = it)) }
                            Spacer(Modifier.width(scaledDp(8f)))
                            Button("Allow pop-up") { a.onOverlay() }
                        }
                        Label(
                            msg.ifEmpty { "If the hotspot is 'not visible', the iPhone has put it to sleep: open Settings > Personal Hotspot on the phone. The radio then joins by itself." },
                            size = 11f, color = C.Dim,
                        )
                    }
                }
                if (debug) Box(Modifier.weight(1f).fillMaxWidth().well().padding(scaledDp(8f))) {
                    LazyColumn(state = list) {
                        items(lines) { l ->
                            Text(
                                l, fontSize = scaledSp(10.5f), fontFamily = FontFamily.Monospace,
                                color = when {
                                    "Drop" in l || "Lost" in l || "Failed" in l || " ! " in l -> C.Warn
                                    "Connected" in l -> C.Ok
                                    else -> C.Text
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Rows in priority order with move-up and two-tap remove; [extra] adds the row's own buttons. */
@Composable
internal fun <T> PriorityList(items: List<T>, name: (T) -> String, sub: (T) -> String, on: (T) -> Boolean, onChange: (List<T>) -> kotlin.Unit, extra: @Composable (T) -> kotlin.Unit) {
    var removing by remember { mutableStateOf("") }
    LaunchedEffect(removing) { if (removing.isNotEmpty()) { kotlinx.coroutines.delay(4_000); removing = "" } }
    Column(Modifier.heightIn(max = scaledDp(150f)).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(scaledDp(5f))) {
        items.forEachIndexed { i, t ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Num("${i + 1}", 20f, if (on(t)) C.Ok else C.Dim)
                Text(name(t), color = C.Text, fontSize = scaledSp(16f), fontFamily = Cond, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Label(sub(t), size = 12f, color = if (on(t)) C.Ok else C.Dim)
                extra(t)
                if (i > 0) Button("Move up") { onChange(items.toMutableList().apply { add(i - 1, removeAt(i)) }) }
                Button(if (removing == name(t)) "Sure?" else "Remove") { if (removing == name(t)) { removing = ""; onChange(items.filterIndexed { j, _ -> j != i }) } else removing = name(t) }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Card(modifier) {
        Column {
            Label(label, size = 10f)
            Num(value, 20f)
        }
    }
}

@Composable
internal fun Toggle(text: String, on: Boolean, onChange: (Boolean) -> kotlin.Unit) {
    Row(
        Modifier.key().semantics { stateDescription = if (on) "On" else "Off" }.clickable { onChange(!on) }.padding(start = scaledDp(14f), end = scaledDp(8f), top = scaledDp(7f), bottom = scaledDp(7f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(9f)),
    ) {
        Text(text, color = if (on) C.Text else C.Dim, fontSize = scaledSp(12.5f), maxLines = 1)
        Box(
            Modifier.size(scaledDp(32f), scaledDp(18f)).clip(RoundedCornerShape(50)).then(if (on) Modifier.background(C.RedFill) else Modifier.background(C.Border)).padding(scaledDp(2.5f)),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) { Box(Modifier.size(scaledDp(13f)).clip(RoundedCornerShape(50)).background(Color.White)) }
    }
}


@Composable
internal fun TextBox(value: String, onChange: (String) -> kotlin.Unit, hint: String, modifier: Modifier, password: Boolean = false, onDone: (() -> kotlin.Unit)? = null) {
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val finish = { kb?.hide(); focus.clearFocus(); onDone?.invoke(); kotlin.Unit }   // the keyboard used to stay up after typing
    Box(modifier.well().padding(horizontal = scaledDp(10f), vertical = scaledDp(8f))) {
        if (value.isEmpty()) Text(hint, color = C.Dim, fontSize = scaledSp(12f), fontFamily = FontFamily.Monospace)
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(color = C.Text, fontSize = scaledSp(14f), fontFamily = FontFamily.Monospace),
            cursorBrush = SolidColor(C.Red),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text, imeAction = if (onDone != null) androidx.compose.ui.text.input.ImeAction.Search else androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { finish() }, onDone = { finish() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
