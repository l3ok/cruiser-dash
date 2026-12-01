package za.lc79.dash.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import za.lc79.dash.data.Dtc
import za.lc79.dash.data.DtcState

class DtcActions(
    val onRead: () -> kotlin.Unit = {},
    val onClear: () -> kotlin.Unit = {},
    val onScanModules: () -> kotlin.Unit = {},
    val onStopScan: () -> kotlin.Unit = {},
)

@Composable
private fun CodeList(title: String, hint: String, codes: List<Dtc>?) {
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(title, size = 14f, color = C.Text)
                Spacer(Modifier.width(scaledDp(10f)))
                Label(hint, size = 11f)
            }
            when {
                codes == null -> Label("No answer, or the ECU does not support this.", size = 12f)
                codes.isEmpty() -> Label("None", size = 14f, color = C.Ok)
                else -> codes.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Num(c.code, 24f, C.Warn, Modifier.width(scaledDp(110f)))
                        Label(c.text.ifEmpty { "No description built in for this code" }, Modifier.weight(1f), size = 14f, color = C.Text)
                    }
                }
            }
        }
    }
}

/** Reads the check-engine status and fault codes from the engine ECU, and clears them (two taps, only when stopped). */
@Composable
fun DtcScreen(s: DtcState, a: DtcActions, modules: za.lc79.dash.data.ModuleScan = za.lc79.dash.data.ModuleScan(), onClose: () -> kotlin.Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f)
        CompositionLocalProvider(LocalScale provides scale) {
            var confirm by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { a.onRead() }
            LaunchedEffect(confirm) { if (confirm) { delay(6_000); confirm = false } }
            Column(Modifier.fillMaxSize().padding(scaledDp(14f)), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("FAULT CODES", size = 18f, color = C.Text)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                        Button(if (s.busy) "WORKING…" else "READ AGAIN") { if (!s.busy) a.onRead() }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button(if (confirm) "TAP AGAIN TO CLEAR" else "CLEAR CODES") {
                            if (s.busy) return@Button
                            if (confirm) { confirm = false; a.onClear() } else confirm = true
                        }
                        Spacer(Modifier.width(scaledDp(8f)))
                        Button("CLOSE", onClose)
                    }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(scaledDp(4f))) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("CHECK-ENGINE LIGHT  ", size = 13f)
                            Label(
                                when (s.mil) { true -> "ON"; false -> "OFF"; null -> "unknown" },
                                size = 15f, color = when (s.mil) { true -> C.Danger; false -> C.Ok; null -> C.Dim },
                            )
                            Spacer(Modifier.width(scaledDp(18f)))
                            Label("STORED CODES COUNTED BY THE ECU  ${s.count ?: "?"}", size = 13f)
                        }
                        if (s.message.isNotEmpty()) Label(s.message, size = 13f, color = C.Warn)
                        Label("Clearing (engine ECU only) erases the codes and freeze-frame data and resets the emissions readiness checks. It also works while driving, but read the codes first: the freeze-frame data shows what the engine was doing when the fault happened. Fix the cause or the light comes back. Permanent codes cannot be cleared.", size = 11f)
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
                    CodeList("STORED", "the codes behind the light", s.stored)
                    CodeList("PENDING", "seen once, not confirmed yet", s.pending)
                    CodeList("PERMANENT", "stay until the fault is fixed", s.permanent)
                    ModulesCard(modules, a)
                }
            }
        }
    }
}

@Composable
private fun ModulesCard(m: za.lc79.dash.data.ModuleScan, a: DtcActions) {
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(6f))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("OTHER CONTROL UNITS", size = 14f, color = C.Text)
                Spacer(Modifier.width(scaledDp(10f)))
                Label("read-only: finds the units on the CAN bus and lists their codes. Nothing is changed or cleared.", Modifier.weight(1f), size = 11f)
                if (m.running) Button("STOP") { a.onStopScan() } else Button("SCAN MODULES") { a.onScanModules() }
            }
            if (m.progress.isNotEmpty()) Label(m.progress, size = 12f, color = if (m.running) C.Warn else C.Dim)
            if (m.finished && m.modules.isEmpty()) Label("No other control unit answered.", size = 13f)
            m.modules.forEach { r ->
                Column {
                    Label("%03X → %03X   ${r.name}".format(r.request, r.response), size = 13f, color = C.Text)
                    when {
                        r.dtcs == null -> Label(r.note, size = 12f)
                        r.dtcs.isEmpty() -> Label("No codes", size = 13f, color = C.Ok)
                        else -> r.dtcs.forEach { d ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Num(d.label, 20f, C.Warn, Modifier.width(scaledDp(150f)))
                                Label((if (d.active) "active now" else "stored") + if (d.confirmed) ", confirmed" else "", Modifier.weight(1f), size = 12f)
                            }
                        }
                    }
                }
            }
        }
    }
}
