package za.lc79.dash.nav

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.wifi.EventLog
import za.lc79.dash.wifi.KeyValues

data class Place(val name: String, val lat: Double, val lon: Double) {
    val coords get() = "%.5f, %.5f".format(java.util.Locale.US, lat, lon)
}

data class PlaceList(val name: String, val places: List<Place>)

/**
 * The text file format (plain .txt or .csv, one place per line):
 *
 *     Home, -26.1234, 28.0567
 *     Farm; -25.9; 28.1
 *     -33.9249, 18.4241, Cape Town      (coordinates first also works)
 *
 * Forgiving on purpose: the first two decimal numbers on a line are latitude and longitude, the rest is the name.
 */
object PlaceFile {
    private val num = Regex("""-?\d{1,3}\.\d+""")

    fun parseLine(raw: String): Place? {
        val line = raw.trim().trimStart('﻿')
        if (line.isEmpty() || line.startsWith("#")) return null
        val m = num.findAll(line).take(2).toList()
        if (m.size < 2) return null
        val lat = m[0].value.toDouble(); val lon = m[1].value.toDouble()
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        var name = line.removeRange(m[1].range).removeRange(m[0].range)
        name = name.replace(Regex("""[\t;,|]+"""), " ").replace("\"", "").replace(Regex("""\s+"""), " ").trim().trim('-', ':', ' ')
        return Place(name.ifEmpty { "%.4f, %.4f".format(java.util.Locale.US, lat, lon) }, lat, lon)
    }

    fun parse(text: String): List<Place> = text.lines().mapNotNull { parseLine(it) }
}

object Geo {
    fun metres(a: Place, lat: Double, lon: Double): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(lat)
        val dp = p2 - p1; val dl = Math.toRadians(lon - a.lon)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * atan2(sqrt(h), sqrt(1 - h))
    }
}

enum class Kind { FAVOURITE, TRIP }

/** The place we last sent Google Maps to. */
data class Dest(val place: Place, val kind: Kind, val index: Int, val startedAt: Long)

/** The pop-up shown when a destination is reached. [next] is only set for a trip with a stop left. */
data class ArrivalPrompt(val arrived: Place, val kind: Kind, val next: Place?, val nextIndex: Int, val stopNo: Int, val total: Int, val listName: String) {
    val canSkip get() = next != null && nextIndex + 1 < total
}

data class PlacesUi(
    val favourites: List<Place> = emptyList(),
    val favStatus: String = "",
    val trips: List<PlaceList> = emptyList(),
    val tripName: String = "",
    val tripNext: Int = 0,
    val tripStatus: String = "",
    val favPath: String = "cruiser/favs",
    val tripPath: String = "cruiser/trips",
    val logPath: String = "cruiser/logs",
    val uploadLogs: Boolean = true,
    val uploadRecordings: Boolean = true,
    val recStatus: String = "",
    val dest: Dest? = null,
    val prompt: ArrivalPrompt? = null,
    val syncing: Boolean = false,
) {
    val trip: PlaceList? get() = trips.firstOrNull { it.name == tripName } ?: trips.firstOrNull()
}

/**
 * Favourites + trips, synced from folders in the radio's Google Drive (every file in the trips folder is one trip, named
 * after the file), with "arrived" detection and the "route to next waypoint" pop-up. Runs in the background service, so it
 * works while Google Maps is in front.
 */
class NavPlanner(
    private val kv: KeyValues,
    val log: EventLog,
    private val navInfo: StateFlow<NavInfo>,
    private val drive: DriveSource,
    private val locate: () -> Pair<Double, Double>?,
    private val launch: (Place) -> Boolean,
    private val toFront: () -> Unit = {},
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _ui = MutableStateFlow(PlacesUi())
    val ui: StateFlow<PlacesUi> = _ui.asStateFlow()

    private var seenActive = false
    private var inactiveSince = 0L
    private var lastTry = 0L
    private var lastOk = 0L

    companion object {
        private const val SEP = "\u0001"
        private const val SEP2 = "\u0002"
        fun tripName(file: String) = file.replace(Regex("""\.(txt|csv|tsv|text)$""", RegexOption.IGNORE_CASE), "").trim().ifEmpty { file }
    }

    init {
        val trips = loadTrips(kv.get("tripsRaw") ?: "")
        val name = kv.get("tripName")?.takeIf { n -> trips.any { it.name == n } } ?: trips.firstOrNull()?.name ?: ""
        val d = kv.get("dest")?.split("|")?.takeIf { it.size == 7 }?.let {
            runCatching { Dest(Place(it[0], it[1].toDouble(), it[2].toDouble()), Kind.valueOf(it[3]), it[4].toInt(), it[5].toLong()) }.getOrNull()
        }
        _ui.value = PlacesUi(
            favourites = PlaceFile.parse(kv.get("favText") ?: ""), favStatus = kv.get("favStatus") ?: "",
            trips = trips, tripName = name, tripNext = kv.get("hp:$name")?.toIntOrNull() ?: 0, tripStatus = kv.get("tripStatus") ?: "",
            favPath = kv.get("favPath") ?: "cruiser/favs", tripPath = kv.get("tripPath") ?: "cruiser/trips",
            logPath = kv.get("logPath") ?: "cruiser/logs", uploadLogs = kv.get("uploadLogs") != "0", uploadRecordings = kv.get("uploadRec") != "0", recStatus = kv.get("recStatus") ?: "", dest = d,
        )
        lastOk = kv.get("lastOk")?.toLongOrNull() ?: 0L
    }

    private fun loadTrips(raw: String): List<PlaceList> =
        raw.split(SEP).mapNotNull { e ->
            val i = e.indexOf(SEP2); if (i < 0) return@mapNotNull null
            PlaceList(e.substring(0, i), PlaceFile.parse(e.substring(i + 1))).takeIf { it.places.isNotEmpty() }
        }

    // ------------------------------------------------------------------------------------------ sync
    fun setFolders(fav: String, trip: String, logs: String = _ui.value.logPath) {
        val f = fav.trim().trim('/').ifEmpty { "cruiser/favs" }; val t = trip.trim().trim('/').ifEmpty { "cruiser/trips" }
        val l = logs.trim().trim('/').ifEmpty { "cruiser/logs" }
        kv.put("favPath", f); kv.put("tripPath", t); kv.put("logPath", l)
        _ui.value = _ui.value.copy(favPath = f, tripPath = t, logPath = l)
        lastOk = 0L; lastTry = 0L
    }

    fun setUploadLogs(on: Boolean) { kv.put("uploadLogs", if (on) "1" else "0"); _ui.value = _ui.value.copy(uploadLogs = on) }

    fun setUploadRecordings(on: Boolean) { kv.put("uploadRec", if (on) "1" else "0"); _ui.value = _ui.value.copy(uploadRecordings = on) }
    fun setRecStatus(s: String) { kv.put("recStatus", s); _ui.value = _ui.value.copy(recStatus = s) }
    fun signedIn() = drive.autoSyncAllowed()
    fun recordingsOn() = _ui.value.uploadRecordings && drive.autoSyncAllowed()

    /** Uploads a file into a sub-folder of the log folder (overwriting a file of the same name); returns a message for the screen. */
    suspend fun uploadTo(sub: String, name: String, mime: String, bytes: ByteArray, replace: Boolean): String {
        val path = _ui.value.logPath + "/" + sub
        return try { drive.upload(path, name, mime, bytes, replace); "Uploaded to Drive: $path/$name" }
        catch (e: Exception) { log.add("! upload of $name failed: ${e.message}"); "Drive upload failed: ${e.message ?: e.javaClass.simpleName}" }
    }

    /** Exported logs go to Drive only when switched on and the user has signed in. */
    fun canUpload() = _ui.value.uploadLogs && drive.autoSyncAllowed()

    /** Uploads one exported file to the log folder; returns a message for the screen. */
    suspend fun uploadLog(name: String, mime: String, bytes: ByteArray): String {
        val path = _ui.value.logPath
        return try { drive.upload(path, name, mime, bytes); "Uploaded to Drive: $path/$name" }
        catch (e: Exception) { log.add("! upload of $name failed: ${e.message}"); "Drive upload failed: ${e.message ?: e.javaClass.simpleName}" }
    }

    /** Uploads [bytes] unless this same content was already uploaded under [key]. Returns the message, or null when nothing was done. */
    suspend fun uploadOnce(key: String, name: String, mime: String, bytes: ByteArray): String? {
        if (!canUpload() || bytes.isEmpty()) return null
        val h = bytes.contentHashCode().toString()
        if (kv.get("up:$key") == h) return null
        val msg = uploadLog(name, mime, bytes)
        if (msg.startsWith("Uploaded")) kv.put("up:$key", h)
        return msg
    }

    /** True when a background sync should run: signed in, and never synced, or the last success is older than six hours (a failure retries after two minutes). */
    fun syncDue(): Boolean {
        if (_ui.value.syncing || !drive.autoSyncAllowed()) return false
        val now = clock()
        return if (lastOk == 0L) now - lastTry > 120_000 else now - lastOk > 6 * 3_600_000L && now - lastTry > 120_000
    }

    suspend fun sync() {
        if (_ui.value.syncing) return
        _ui.value = _ui.value.copy(syncing = true)
        lastTry = clock()
        val stamp = hhmm()
        var ok = true
        val u0 = _ui.value
        try {
            val files = drive.list(u0.favPath)
            val texts = files.take(60).mapNotNull { f -> try { drive.read(f) } catch (e: DriveException) { throw e } catch (e: Exception) { log.add("! ${f.name}: ${e.message}"); null } }
            val places = texts.flatMap { PlaceFile.parse(it) }.distinct()
            if (places.isEmpty()) { ok = false; setFav(if (files.isEmpty()) "folder ${u0.favPath} is empty" else "no places found (each line: name, latitude, longitude)") }
            else { kv.put("favText", texts.joinToString("\n")); setFav("${places.size} places from ${files.size} file${if (files.size == 1) "" else "s"} · synced $stamp"); _ui.value = _ui.value.copy(favourites = places) }
        } catch (e: Exception) { ok = false; log.add("! favourites sync: ${e.message}"); setFav("sync failed: ${e.message}") }
        try {
            val files = drive.list(u0.tripPath)
            val trips = files.take(80).mapNotNull { f ->
                try { drive.read(f).let { t -> PlaceList(tripName(f.name), PlaceFile.parse(t)).takeIf { it.places.isNotEmpty() }?.let { it to t } } }
                catch (e: DriveException) { throw e } catch (e: Exception) { log.add("! ${f.name}: ${e.message}"); null }
            }
            if (trips.isEmpty()) { ok = false; setTrip(if (files.isEmpty()) "folder ${u0.tripPath} is empty" else "no places found in the trip files") }
            else {
                kv.put("tripsRaw", trips.joinToString(SEP) { it.first.name + SEP2 + it.second })
                val cur = _ui.value
                val lists = trips.map { it.first }
                val name = lists.firstOrNull { it.name == cur.tripName }?.name ?: lists.first().name
                setTrip("${lists.size} trip${if (lists.size == 1) "" else "s"} · synced $stamp")
                _ui.value = _ui.value.copy(trips = lists, tripName = name, tripNext = progress(name, lists.first { it.name == name }.places.size))
            }
        } catch (e: Exception) { ok = false; log.add("! trips sync: ${e.message}"); setTrip("sync failed: ${e.message}") }
        if (ok) { lastOk = clock(); kv.put("lastOk", lastOk.toString()); log.add("Drive sync OK") }
        _ui.value = _ui.value.copy(syncing = false)
    }

    private fun setFav(s: String) { kv.put("favStatus", s); _ui.value = _ui.value.copy(favStatus = s) }
    private fun setTrip(s: String) { kv.put("tripStatus", s); _ui.value = _ui.value.copy(tripStatus = s) }
    private fun hhmm(): String { val t = clock(); return "%02d:%02d".format((t / 3_600_000 + 2) % 24, (t / 60_000) % 60) }
    private fun progress(name: String, size: Int) = (kv.get("hp:$name")?.toIntOrNull() ?: 0).coerceIn(0, size)

    // ------------------------------------------------------------------------------------------ trip list
    fun selectTrip(name: String) {
        val l = _ui.value.trips.firstOrNull { it.name == name } ?: return
        kv.put("tripName", name)
        _ui.value = _ui.value.copy(tripName = name, tripNext = progress(name, l.places.size))
    }

    fun restartTrip() { setProgress(0) }

    private fun setProgress(i: Int) {
        val u = _ui.value
        val size = u.trip?.places?.size ?: 0
        val v = i.coerceIn(0, size)
        kv.put("hp:${u.trip?.name ?: u.tripName}", v.toString())
        _ui.value = u.copy(tripNext = v)
    }

    // ------------------------------------------------------------------------------------------ go / arrive
    fun goFavourite(p: Place) = start(Dest(p, Kind.FAVOURITE, 0, clock()))

    /** Route to stop [index] of the selected trip. */
    fun goTrip(index: Int) {
        val p = _ui.value.trip?.places?.getOrNull(index) ?: return
        setProgress(index)
        start(Dest(p, Kind.TRIP, index, clock()))
    }

    /** Route to the next unvisited stop. */
    fun goNext() = goTrip(_ui.value.tripNext)

    private fun start(d: Dest) {
        seenActive = false; inactiveSince = 0L
        if (!launch(d.place)) { log.add("! could not start Google Maps navigation to ${d.place.name}"); return }
        log.add("navigating to ${d.place.name} (${d.place.coords})")
        saveDest(d)
        _ui.value = _ui.value.copy(dest = d, prompt = null)
    }

    private fun saveDest(d: Dest?) {
        kv.put("dest", d?.let { "${it.place.name.replace("|", " ")}|${it.place.lat}|${it.place.lon}|${it.kind}|${it.index}|${it.startedAt}|1" } ?: "")
    }

    fun cancelDest() { saveDest(null); _ui.value = _ui.value.copy(dest = null) }

    /** Called every couple of seconds. Raises the arrival prompt when we are at the destination. */
    fun tick() {
        val u = _ui.value
        val d = u.dest ?: return
        if (u.prompt != null) return
        val now = clock()
        val info = navInfo.value
        if (info.active) { seenActive = true; inactiveSince = 0L } else if (seenActive && inactiveSince == 0L) inactiveSince = now
        val fix = locate()
        val dist = fix?.let { Geo.metres(d.place, it.first, it.second) }
        val settled = now - d.startedAt > 15_000
        val reason = when {
            info.active && info.arrived && settled -> "Google Maps says arrived"
            settled && dist != null && dist <= 200 -> "within ${dist.toInt()} m"
            settled && seenActive && !info.active && dist != null && dist <= 600 -> "navigation ended ${dist.toInt()} m away"
            else -> null
        }
        if (reason != null) { arrive(d, reason); return }
        // navigation ended well away from the destination (cancelled), or the destination is stale
        if (seenActive && !info.active && inactiveSince != 0L && now - inactiveSince > 90_000) { log.add("navigation ended before arrival, forgetting ${d.place.name}"); cancelDest() }
        else if (now - d.startedAt > 12 * 3_600_000L) { log.add("destination ${d.place.name} expired"); cancelDest() }
    }

    private fun arrive(d: Dest, reason: String) {
        log.add("ARRIVED at ${d.place.name} ($reason)")
        saveDest(null)
        val u = _ui.value
        var prompt = ArrivalPrompt(d.place, d.kind, null, 0, 0, 0, "")
        var ui = u.copy(dest = null)
        if (d.kind == Kind.TRIP) {
            val l = u.trip
            if (l != null) {
                val ni = d.index + 1
                kv.put("hp:${l.name}", ni.coerceAtMost(l.places.size).toString())
                ui = ui.copy(tripNext = ni.coerceAtMost(l.places.size))
                prompt = ArrivalPrompt(d.place, d.kind, l.places.getOrNull(ni), ni, d.index + 1, l.places.size, l.name)
            }
        }
        _ui.value = ui.copy(prompt = prompt)
        try { toFront() } catch (_: Exception) {}
    }

    fun promptRoute() {
        val p = _ui.value.prompt ?: return
        _ui.value = _ui.value.copy(prompt = null)
        if (p.next != null) goTrip(p.nextIndex)
    }

    /** Skip the stop that comes next and route to the one after it. */
    fun promptSkip() {
        val p = _ui.value.prompt ?: return
        _ui.value = _ui.value.copy(prompt = null)
        if (p.canSkip) goTrip(p.nextIndex + 1)
    }

    fun dismissPrompt() { _ui.value = _ui.value.copy(prompt = null) }
}
