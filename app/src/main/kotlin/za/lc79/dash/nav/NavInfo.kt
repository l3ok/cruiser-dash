package za.lc79.dash.nav

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.wifi.EventLog

/** What the dashboard shows for a running Google Maps navigation session. */
data class NavInfo(
    val active: Boolean = false,
    val distance: String = "",       // distance to the next manoeuvre, e.g. "400 m"
    val instruction: String = "",    // e.g. "Turn left onto Jan Smuts Ave"
    val eta: String = "",            // arrival clock time, e.g. "18:32"
    val remaining: String = "",      // e.g. "12 min · 6.2 km"
    val arrow: Bitmap? = null,       // the manoeuvre icon from the notification, when Maps provides one
    val updatedAt: Long = 0,
) {
    /** Google Maps is announcing the end of the route ("You have arrived"), not just "destination on the right". */
    val arrived: Boolean get() = active && Regex("""\barrived\b|aangekom""", RegexOption.IGNORE_CASE).containsMatchIn(instruction)
}

/**
 * Turns the text found in Google Maps' navigation notification into fields. Maps changes its layout between versions
 * and languages, so this is deliberately forgiving: it looks for patterns (a distance, a clock time, "NN min") instead of
 * fixed positions, and treats the longest leftover phrase as the instruction.
 */
object NavParser {
    private val sep = Regex("""\s*[•·|\n]\s*""")
    private val distRe = Regex("""(?:^|\b)(?:in\s+)?(\d+(?:[.,]\d+)?)\s?(km|m|mi|ft|yd)\b""", RegexOption.IGNORE_CASE)
    private val etaRe = Regex("""\b(\d{1,2}:\d{2})(?:\s?(am|pm))?\b""", RegexOption.IGNORE_CASE)
    private val durRe = Regex("""\b(?:\d+\s?h(?:r|ours?)?\s?)?\d+\s?min(?:s|utes?)?\b""", RegexOption.IGNORE_CASE)
    private val arrivedRe = Regex("""arriv|destination|bestemming|aangekom""", RegexOption.IGNORE_CASE)

    fun parse(raw: List<String>): NavInfo {
        val parts = raw.flatMap { it.split(sep) }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (parts.isEmpty()) return NavInfo()
        var distance = ""; var eta = ""; var duration = ""; var tripKm = ""
        val leftovers = ArrayList<String>()
        for (p in parts) {
            var rest = p
            val d = distRe.find(rest)
            val onlyDistance = d != null && d.range.first == 0 && rest.removeRange(d.range).trim().trimStart('(', ')', '-', ',').isBlank()
            val et = etaRe.find(rest)
            val du = durRe.find(rest)
            when {
                d != null && onlyDistance -> { if (distance.isEmpty()) distance = fmtDist(d) else if (tripKm.isEmpty()) tripKm = fmtDist(d) }
                du != null || et != null -> {
                    if (du != null) { duration = du.value; rest = rest.replace(du.value, " ") }
                    if (et != null) { eta = et.value; rest = rest.replace(et.value, " ") }
                    val km = distRe.find(rest)
                    if (km != null) { tripKm = fmtDist(km); rest = rest.replace(km.value, " ") }
                    rest = rest.replace(Regex("""\b(eta|arrive[s]?|arrival|at)\b""", RegexOption.IGNORE_CASE), " ").replace(Regex("""[()]"""), " ").trim()
                    if (rest.length > 3) leftovers += rest
                }
                else -> {
                    // "In 200 m, turn right" / "400 m Turn left onto X": split the distance off the front
                    if (d != null && d.range.first <= 3 && distance.isEmpty()) {
                        distance = fmtDist(d); rest = rest.removeRange(d.range).trim().trimStart(',', '-', ':', ' ')
                    }
                    if (rest.isNotBlank()) leftovers += rest
                }
            }
        }
        // A phrase with a driving verb is the manoeuvre; keep a street name that goes with it. Otherwise the longest phrase.
        val verbs = Regex("""\b(turn|head|continue|keep|merge|take|exit|roundabout|u-turn|slight|sharp|ramp|follow|arrive|arrived|destination)\b""", RegexOption.IGNORE_CASE)
        val ordered = leftovers.sortedWith(compareByDescending<String> { arrivedRe.containsMatchIn(it) && it.contains("arriv", true) }.thenByDescending { verbs.containsMatchIn(it) }.thenByDescending { it.length })
        val instruction = when {
            ordered.isEmpty() -> ""
            ordered.size >= 2 && verbs.containsMatchIn(ordered[0]) && !verbs.containsMatchIn(ordered[1]) && ordered[0].length + ordered[1].length <= 60 ->
                "${ordered[0]}  ·  ${ordered[1]}"
            else -> ordered[0]
        }
        val remaining = listOf(duration, tripKm).filter { it.isNotEmpty() }.joinToString("  ·  ")
        val arrived = arrivedRe.containsMatchIn(instruction)
        return NavInfo(
            active = true, distance = if (arrived) "" else distance,
            instruction = instruction, eta = eta, remaining = remaining,
        )
    }

    private fun fmtDist(m: MatchResult) = "${m.groupValues[1]} ${m.groupValues[2].lowercase()}"
}

/** Process-wide holder so the notification listener (a separate service) can feed the UI. */
class NavHolder(private val clock: () -> Long = { System.currentTimeMillis() }) {
    val log = EventLog()
    private val _info = MutableStateFlow(NavInfo())
    val info: StateFlow<NavInfo> = _info.asStateFlow()
    private var lastRaw = ""
    private val _listener = MutableStateFlow(false)
    /** True while Android has the notification listener bound. "Access granted" alone does not mean it is running. */
    val listener: StateFlow<Boolean> = _listener.asStateFlow()
    fun setListener(on: Boolean, why: String) { if (_listener.value != on || on) log.add("listener ${if (on) "CONNECTED" else "DISCONNECTED"} ($why)"); _listener.value = on }

    fun update(raw: List<String>, arrow: Bitmap?) {
        val key = raw.joinToString("¦")
        if (key != lastRaw) { lastRaw = key; log.add("maps: " + raw.joinToString("  |  ")) }
        _info.value = NavParser.parse(raw).copy(arrow = arrow, updatedAt = clock())
    }

    fun clear(why: String) {
        if (_info.value.active) log.add("navigation ended ($why)")
        lastRaw = ""
        _info.value = NavInfo()
    }
}
