package za.lc79.dash.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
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
            Label("Diagnostics", size = 13f)
            Label(
                if (c.count == 0) "No crashes recorded." else "${c.count} crash record${if (c.count == 1) "" else "s"}. Latest: ${c.last}",
                size = 12f, color = if (c.count == 0) C.Ok else C.Warn,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button("Export crash log") { msg = a.onExport()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                Spacer(Modifier.width(scaledDp(8f)))
                if (c.count > 0) Button("Clear") { a.onClear(); msg = "Cleared." }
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
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Label("Background start", size = 13f)
            Label(
                if (running) "Background service is running." else "Background service is not running (it starts when the radio boots, when Bluetooth connects, or within 15 minutes).",
                size = 12f, color = if (running) C.Ok else C.Warn,
            )
            Label(
                if (exempt) "Battery optimisation: app is exempt." else "Battery optimisation: not exempt. Allow it so the radio does not freeze the app in the background.",
                size = 12f, color = if (exempt) C.Ok else C.Warn,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!exempt) {
                    Button("Allow background running") {
                        try {
                            ctx.startActivity(android.content.Intent(
                                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                android.net.Uri.parse("package:${ctx.packageName}"),
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) { msg = "This radio has no such setting screen." }
                    }
                    Spacer(Modifier.width(scaledDp(8f)))
                }
                if (msg.isNotEmpty()) Label(msg, size = 12f, color = C.Ok)
            }
            val auto = za.lc79.dash.AutoStart
            val home = remember(tick) { auto.homeEnabled(ctx) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Toggle("Start with the radio (home app)", home) { on ->
                    auto.setHomeEnabled(ctx, on); tick++
                    try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    catch (e: Exception) { msg = if (on) "Press Home, choose Cruiser Dash, then Always." else "Press Home and choose your launcher." }
                }
                if (home) {
                    Spacer(Modifier.width(scaledDp(8f)))
                    val others = remember(tick) { auto.launchers(ctx) }
                    val cur = remember(tick) { auto.launcher(ctx) }
                    val name = cur?.let { try { ctx.packageManager.getActivityInfo(it, 0).loadLabel(ctx.packageManager).toString() } catch (_: Exception) { it.packageName } } ?: "Cruiser Dash"
                    Button("Home button opens: $name") {
                        auto.setLauncher(ctx, others.getOrNull(others.indexOf(cur) + 1)); tick++
                    }
                }
            }
            Label(
                "This radio stops apps when the ignition goes off. Switch this on and choose Cruiser Dash as the home app, and Android opens the dashboard at start. Home then shows the dashboard, and Home again your apps (or pick another launcher for the Home button).",
                size = 12f,
            )
        }
    }
}

class DebugActions(
    val onObdLog: () -> kotlin.Unit = {},
    val onNavLog: () -> kotlin.Unit = {},
    val onRadioProbe: () -> kotlin.Unit = {},
    val onExportSystem: () -> kotlin.Unit = {},
    val onReportOnly: () -> kotlin.Unit = {},
    val onOpenDevOptions: () -> kotlin.Unit = {},
    val radioMessage: String = "",
)

/** Everything meant for finding faults rather than driving: logs, exports and probes. Collapsed until opened. */
@Composable
fun DebugCard(c: CrashSummary, a: DiagActions, d: DebugActions) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    var msg by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Label((if (open) "▾ " else "▸ ") + "Debug", Modifier.fillMaxWidth().clickable { open = !open }, size = 13f)
            if (open) {
                Label("Logs, exports and probes for finding faults. Exports upload to the Drive logs folder when signed in.", size = 12f)
                Label(
                    if (c.count == 0) "No crashes recorded." else "${c.count} crash record${if (c.count == 1) "" else "s"}. Latest: ${c.last}",
                    size = 12f, color = if (c.count == 0) C.Ok else C.Warn,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button("Export crash log") { msg = a.onExport()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                    Spacer(Modifier.width(scaledDp(8f)))
                    if (c.count > 0) { Button("Clear crashes") { a.onClear(); msg = "Cleared." }; Spacer(Modifier.width(scaledDp(8f))) }
                    Button("Export start log") { msg = a.onExportStartup()?.let { "Saved Downloads/$it" } ?: "Export failed" }
                }
                key(tick) { za.lc79.dash.util.StartupJournal.lines(ctx).takeLast(8).forEach { Label(it, size = 11f) } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button("Refresh start log") { tick++ }
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("OBD log / scans", d.onObdLog)
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("Maps nav log", d.onNavLog)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button("Radio probe", d.onRadioProbe)
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("Report only", d.onReportOnly)
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button("Export system files", d.onExportSystem)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button("Open developer options", d.onOpenDevOptions)
                    Spacer(Modifier.width(scaledDp(8f)))
                    Label("Jumps straight past the car's own settings screen, to Android's USB debugging toggle.", size = 11f)
                }
                if (d.radioMessage.isNotBlank()) Label(d.radioMessage, size = 12f, color = C.Warn)
                if (msg.isNotEmpty()) Label(msg, size = 12f, color = C.Ok)
            }
        }
    }
}
