package za.lc79.dash.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import za.lc79.dash.data.LinkState
import za.lc79.dash.settings.VictronConfig

/** 2nd-battery shunt: Bluetooth address and encryption key, typed here and saved on the device (never in the app file). */
@Composable
fun VictronCard(cfg: VictronConfig, link: LinkState, onSave: (String, String) -> String?) {
    var mac by remember(cfg.mac) { mutableStateOf(cfg.mac) }
    var key by remember(cfg.key) { mutableStateOf(cfg.key) }
    var show by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(true) }
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Label("2ND BATTERY (VICTRON SMARTSHUNT)", size = 13f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("MAC ADDRESS", Modifier.width(scaledDp(110f)), size = 12f)
                TextBox(mac, { mac = it }, "AA:BB:CC:DD:EE:FF", Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("ENCRYPTION KEY", Modifier.width(scaledDp(110f)), size = 12f)
                TextBox(key, { key = it }, "32 hex digits", Modifier.weight(1f), password = !show)
                Spacer(Modifier.width(scaledDp(8f)))
                Button(if (show) "HIDE" else "SHOW") { show = !show }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button("SAVE") {
                    val err = onSave(mac, key)
                    ok = err == null; msg = err ?: "Saved."
                }
                Spacer(Modifier.width(scaledDp(10f)))
                Label(
                    if (msg.isNotEmpty()) msg else when {
                        !cfg.configured -> "Not set up: the battery card stays empty."
                        link == LinkState.LIVE -> "Shunt connected."
                        link == LinkState.WRONG_KEY -> "The key does not match the shunt: copy it again."
                        link == LinkState.SCANNING -> "Looking for the shunt…"
                        else -> "Saved. Waiting for the shunt (${link.name.lowercase().replace('_', ' ')})."
                    },
                    Modifier.weight(1f), size = 12f,
                    color = if (msg.isNotEmpty() && !ok || link == LinkState.WRONG_KEY) C.Warn else if (link == LinkState.LIVE) C.Ok else C.Dim,
                )
            }
            Label("VictronConnect > the shunt > Settings > Product info > Instant readout details. Kept only on this device.", size = 11f)
        }
    }
}
