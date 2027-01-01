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
import za.lc79.dash.nav.AuthUi
import za.lc79.dash.nav.PlacesUi

class DriveActions(
    val onSave: (String, String, String) -> kotlin.Unit = { _, _, _ -> },
    val onToggleUpload: (Boolean) -> kotlin.Unit = {},
    val onToggleRecordings: (Boolean) -> kotlin.Unit = {},
    val onUploadRecordingsNow: () -> kotlin.Unit = {},
    val onSignIn: () -> kotlin.Unit = {},
    val onCycle: () -> kotlin.Unit = {},
    val onSync: () -> kotlin.Unit = {},
)

/** Google account + the two Drive folders the favourites and trips are read from. */
@Composable
fun DriveCard(places: PlacesUi, auth: AuthUi, a: DriveActions) {
    var fav by remember(places.favPath) { mutableStateOf(places.favPath) }
    var trip by remember(places.tripPath) { mutableStateOf(places.tripPath) }
    var logs by remember(places.logPath) { mutableStateOf(places.logPath) }
    Card(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(scaledDp(8f))) {
            Label("Google Drive (favourites and trips)", size = 13f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Account", Modifier.width(scaledDp(110f)), size = 13f)
                Label(
                    if (auth.account.isEmpty()) "none" else auth.account + if (auth.accounts > 1) "  (1 of ${auth.accounts})" else "",
                    Modifier.weight(1f), size = 14f, color = C.Text,
                )
                if (auth.account.isNotEmpty()) { Button("Change") { a.onCycle() }; Spacer(Modifier.width(scaledDp(8f))) }
                Button(if (auth.granted) "Re-sign in" else "Sign in") { a.onSignIn() }
            }
            if (auth.status.isNotEmpty() || auth.granted)
                Label(if (auth.status.isNotEmpty()) auth.status else "Signed in.", size = 12f, color = if (auth.granted && !auth.status.startsWith("Sign-in failed") && !auth.status.startsWith("Google")) C.Ok else C.Warn)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Favourites folder", Modifier.width(scaledDp(110f)), size = 12f)
                TextBox(fav, { fav = it }, "cruiser/favs", Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Trips folder", Modifier.width(scaledDp(110f)), size = 12f)
                TextBox(trip, { trip = it }, "cruiser/trips", Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Uploads folder", Modifier.width(scaledDp(110f)), size = 12f)
                TextBox(logs, { logs = it }, "cruiser/logs", Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Exports", Modifier.width(scaledDp(110f)), size = 12f)
                Toggle("Upload too", places.uploadLogs) { a.onToggleUpload(it) }
                Spacer(Modifier.width(scaledDp(10f)))
                Label("Exported files always go to Downloads; this also sends them to the uploads folder, which the app creates itself.", Modifier.weight(1f), size = 11f)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Recordings", Modifier.width(scaledDp(110f)), size = 12f)
                Toggle("Auto-upload", places.uploadRecordings) { a.onToggleRecordings(it) }
                Spacer(Modifier.width(scaledDp(10f)))
                Button("Upload now") { a.onUploadRecordingsNow() }
                Spacer(Modifier.width(scaledDp(10f)))
                Label(
                    places.recStatus.ifEmpty { "The daily graph recordings and trip files, sent when finished (a few MB a day)." },
                    Modifier.weight(1f), size = 11f,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(if (places.syncing) "Syncing…" else "Save & sync") { a.onSave(fav, trip, logs) }
                Spacer(Modifier.width(scaledDp(10f)))
                Label("Folders are paths in My Drive. Reading never changes your files.", size = 11f)
            }
            Label("favourites: ${places.favStatus.ifEmpty { "not synced yet" }}", size = 11f)
            Label("trips: ${places.tripStatus.ifEmpty { "not synced yet" }}", size = 11f)
        }
    }
}
