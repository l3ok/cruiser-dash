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
import za.lc79.dash.update.UpdateUi

class UpdateActions(
    val onCheck: (String, String) -> kotlin.Unit = { _, _ -> },
    val onDownload: () -> kotlin.Unit = {},
    val onInstall: () -> kotlin.Unit = {},
)

/** Software updates from the app's GitHub releases. */
@Composable
fun UpdateCard(u: UpdateUi, a: UpdateActions, debug: Boolean = false) {
    var repo by remember(u.repo) { mutableStateOf(u.repo) }
    var token by remember(u.token) { mutableStateOf(u.token) }
    var show by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Software update", Modifier.weight(1f), size = 13f)
                Label("installed: version ${u.current}", size = 13f, color = C.Text)
            }
            if (debug) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("GitHub repo", Modifier.width(scaledDp(110f)), size = 12f)
                    TextBox(repo, { repo = it }, "owner/name", Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Token", Modifier.width(scaledDp(110f)), size = 12f)
                    TextBox(token, { token = it }, "only for a private repository (read-only)", Modifier.weight(1f), password = !show)
                    Spacer(Modifier.width(scaledDp(8f)))
                    Button(if (show) "Hide" else "Show") { show = !show }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(if (u.busy && u.progress < 0) "Working…" else "Check now") { a.onCheck(repo, token) }
                Spacer(Modifier.width(scaledDp(8f)))
                if (u.available && !u.downloaded) { Button("Download ${u.latest?.tag ?: ""}") { a.onDownload() }; Spacer(Modifier.width(scaledDp(8f))) }
                if (u.available && u.downloaded) { Button("Install ${u.latest?.tag ?: ""}") { a.onInstall() }; Spacer(Modifier.width(scaledDp(8f))) }
                Label(
                    if (u.progress >= 0) "Downloading… ${u.progress}%" else u.status.ifEmpty { "Not checked yet." },
                    Modifier.weight(1f), size = 12f, color = if (u.available) C.Ok else C.Dim,
                )
            }
            val notes = u.latest?.notes.orEmpty().lines().filter { it.isNotBlank() }.take(3).joinToString("  ·  ")
            if (u.available && notes.isNotEmpty()) Label("What's new: $notes", size = 11f)
        }
    }
}
