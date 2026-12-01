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
