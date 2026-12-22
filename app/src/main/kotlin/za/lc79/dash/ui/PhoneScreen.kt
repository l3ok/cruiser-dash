package za.lc79.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontFamily
import za.lc79.dash.phone.Phone
import za.lc79.dash.phone.PhoneConfig
import za.lc79.dash.phone.PhoneLink
import za.lc79.dash.phone.PhoneUi
import za.lc79.dash.phone.macKey
import za.lc79.dash.wifi.EventLog

class PhoneActions(
    val onSave: (PhoneConfig) -> kotlin.Unit = {},
    val onConnect: (String) -> kotlin.Unit = {},
    val onDisconnect: () -> kotlin.Unit = {},
    val onRefresh: () -> kotlin.Unit = {},
    val onExport: () -> String? = { null },
)

/** Phone priority, the hotspot each phone provides, and what the link has been doing. Opened by tapping the BT dot. */
@Composable
fun PhoneScreen(ui: PhoneUi, cfg: PhoneConfig, hotspots: List<String>, log: EventLog, a: PhoneActions, onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            var msg by remember { mutableStateOf("") }
            val version by log.version.collectAsState()
            val lines = remember(version) { log.lines() }
            val list = rememberLazyListState()
            LaunchedEffect(version) { if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
            val onMac = ui.connected?.mac?.let(::macKey)
            fun isOn(p: Phone) = ui.link == PhoneLink.CONNECTED && macKey(p.mac) == onMac

            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    Label("PHONES", size = 16f, color = C.Text)
                    Pill(
                        when { !ui.available -> "NOT AVAILABLE"; ui.inCall -> "IN A CALL"; ui.link == PhoneLink.CONNECTED -> (ui.connected?.name ?: "CONNECTED") + (ui.batteryPct?.let { " · $it%" } ?: ""); ui.link == PhoneLink.CONNECTING -> "CONNECTING"; else -> "NO PHONE" },
                        when { !ui.available -> C.Dim; ui.link == PhoneLink.CONNECTED -> C.Ok; ui.link == PhoneLink.CONNECTING -> C.Warn; else -> C.Danger },
                    )
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(scaledDp(8f), Alignment.End)) {
                        if (ui.link == PhoneLink.CONNECTED) Button("DISCONNECT", a.onDisconnect)
                        Button("REFRESH", a.onRefresh)
                        Button("EXPORT") { msg = a.onExport()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                        Button("CLOSE", onClose)
                    }
                }
                if (ui.status.isNotEmpty() || msg.isNotEmpty()) Label(msg.ifEmpty { ui.status }, size = 12f, color = C.Warn)
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                        Label(if (cfg.phones.isEmpty()) "NO PHONES CHOSEN YET: ADD ONE BELOW, THE FIRST IS THE PRIMARY" else "PRIORITY · 1 IS THE PRIMARY PHONE", size = 11f)
                        PriorityList(cfg.phones, { it.name }, { if (isOn(it)) "connected" + (ui.batteryPct?.let { p -> " · battery $p%" } ?: "") else "" }, ::isOn, { a.onSave(cfg.copy(phones = it)) }) { p ->
                            Button("HOTSPOT: ${p.ssid.ifEmpty { "none" }}") {
                                val options = listOf("") + hotspots
                                val next = options[(options.indexOf(p.ssid) + 1) % options.size]
                                msg = if (hotspots.isEmpty()) "Save the phone's hotspot on the WI-FI screen first, then link it here." else ""
                                a.onSave(cfg.copy(phones = cfg.phones.map { if (it.mac == p.mac) it.copy(ssid = next) else it }))
                            }
                            if (!isOn(p)) Button("CONNECT") { a.onConnect(p.mac) }
                        }
                        val others = (ui.paired + listOfNotNull(ui.connected)).distinctBy { macKey(it.mac) }.filter { o -> cfg.phones.none { macKey(it.mac) == macKey(o.mac) } }
                        if (others.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                            Label("PAIRED:", size = 12f)
                            for (o in others.take(5)) Chip("+ ${o.name}", Modifier.weight(1f, fill = false)) { a.onSave(cfg.copy(phones = cfg.phones + o)) }
                        } else if (cfg.phones.isEmpty()) Label("Pair the phone in the radio's own Bluetooth app, then tap REFRESH.", size = 12f)
                        Row(horizontalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                            Toggle("AUTO-CONNECT BY PRIORITY", cfg.autoConnect) { a.onSave(cfg.copy(autoConnect = it)) }
                            Toggle("WAKE A HIDDEN HOTSPOT", cfg.wakeHotspot) { a.onSave(cfg.copy(wakeHotspot = it)) }
                        }
                        Label("When the linked hotspot stays hidden for a minute, the phone is disconnected and reconnected so its automation switches the hotspot on (at most 3 times, never in a call; music pauses for a few seconds).", size = 11f)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(scaledDp(8f))).background(C.Card).padding(scaledDp(8f))) {
                    LazyColumn(state = list) {
                        items(lines) { l -> Text(l, fontSize = scaledSp(10.5f), fontFamily = FontFamily.Monospace, color = if (" ! " in l) C.Warn else C.Text) }
                    }
                }
            }
        }
    }
}
