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
import za.lc79.dash.util.CrashSummary

class DiagActions(
    val onExport: () -> String? = { null },
    val onClear: () -> kotlin.Unit = {},
    val onExportStartup: () -> String? = { null },
)

/** Crash records kept on the device, for finding out why the app stopped. */
@Composable
fun DiagCard(c: CrashSummary, a: DiagActions) {
    var msg by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Label("DIAGNOSTICS", size = 13f)
            Label(
                if (c.count == 0) "No crashes recorded." else "${c.count} crash record${if (c.count == 1) "" else "s"}. Latest: ${c.last}",
                size = 12f, color = if (c.count == 0) C.Ok else C.Warn,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button("EXPORT CRASH LOG") { msg = a.onExport()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                Spacer(Modifier.width(scaledDp(8f)))
                if (c.count > 0) Button("CLEAR") { a.onClear(); msg = "Cleared." }
                Spacer(Modifier.width(scaledDp(10f)))
                if (msg.isNotEmpty()) Label(msg, size = 12f, color = C.Ok)
            }
        }
    }
}

/** Whether the background service is alive and how it got started (or why it did not), from the on-device journal. */
@Composable
fun BackgroundCard(a: DiagActions) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var msg by remember { mutableStateOf("") }
    val running = za.lc79.dash.DashService.running
    val exempt = remember(tick) {
        try { (ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(ctx.packageName) } catch (_: Exception) { false }
    }
    val lines = remember(tick) { za.lc79.dash.util.StartupJournal.lines(ctx).takeLast(6) }
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Label("BACKGROUND START", size = 13f)
            Label(
                if (running) "Background service is running." else "Background service is NOT running (it starts when the radio boots, when Bluetooth connects, or within 15 minutes).",
                size = 12f, color = if (running) C.Ok else C.Warn,
            )
            Label(
                if (exempt) "Battery optimisation: app is exempt." else "Battery optimisation: not exempt. Allow it so the radio does not freeze the app in the background.",
                size = 12f, color = if (exempt) C.Ok else C.Warn,
            )
            lines.forEach { Label(it, size = 11f) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!exempt) {
                    Button("ALLOW BACKGROUND RUNNING") {
                        try {
                            ctx.startActivity(android.content.Intent(
                                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                android.net.Uri.parse("package:${ctx.packageName}"),
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) { msg = "This radio has no such setting screen." }
                    }
                    Spacer(Modifier.width(scaledDp(8f)))
                }
                Button("REFRESH") { tick++ }
                Spacer(Modifier.width(scaledDp(8f)))
                Button("EXPORT START LOG") { msg = a.onExportStartup()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                Spacer(Modifier.width(scaledDp(10f)))
                if (msg.isNotEmpty()) Label(msg, size = 12f, color = C.Ok)
            }
        }
    }
}
