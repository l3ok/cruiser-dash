package za.lc79.dash.wifi

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class WifiPhase { OFF, NOT_CONFIGURED, CONNECTED, CONNECTING, DISCONNECTED_VISIBLE, DISCONNECTED_HIDDEN, DISCONNECTED }

/** What the UI shows. [lastCause] is a plain-English guess at why the last drop happened. */
data class WifiUi(
    val phase: WifiPhase = WifiPhase.NOT_CONFIGURED,
    val ssid: String = "",
    val rssi: Int? = null,
    val freqMhz: Int? = null,
    val linkMbps: Int? = null,
    val ip: String? = null,
    val internetOk: Boolean? = null,
    val connectedSinceMs: Long = 0,
    val drops: Int = 0,
    val lastCause: String = "",
    val note: String = "",
)

data class WifiNet(val ssid: String, val password: String)

/** [networks] is in priority order: the first one that is in range is used. */
data class WifiConfig(
    val networks: List<WifiNet> = emptyList(),
    val autoConnect: Boolean = true,
    val keepAwake: Boolean = true,
    val probe: Boolean = true,
    val showAtBoot: Boolean = false,
)

/** Networks in the order to try them: the connected phone's own hotspot first, then the saved priority. */
fun networkOrder(nets: List<WifiNet>, linkedSsid: String?): List<WifiNet> = nets.sortedBy { if (it.ssid == linkedSsid) 0 else 1 }

/**
 * The network to join now: the first of [order] that is in the air and not in [failing]. When none is seen (a sleeping iPhone
 * hotspot does not advertise), each [attempt] tries the next one.
 */
fun chooseNetwork(order: List<WifiNet>, visible: Set<String>, failing: Set<String>, attempt: Int): WifiNet? =
    order.firstOrNull { it.ssid in visible && it.ssid !in failing } ?: order.firstOrNull { it.ssid in visible }
        ?: if (order.isEmpty()) null else order[attempt % order.size]

/** A network seen in the latest scan (strongest access point per name). */
data class NearbyNet(val ssid: String, val rssi: Int, val freqMhz: Int)

data class RawScan(val ssid: String?, val rssi: Int, val freqMhz: Int)

/**
 * Picker contents: unique names, strongest access point each, strongest first. Blank (hidden) names are dropped, and
 * the network the radio is on right now is always included even if the last scan missed it.
 */
fun nearbyFrom(raw: List<RawScan>, connectedSsid: String? = null, connectedRssi: Int? = null, connectedFreq: Int? = null): List<NearbyNet> {
    val best = HashMap<String, NearbyNet>()
    for (r in raw) {
        val name = r.ssid?.trim().orEmpty()
        if (name.isEmpty() || name == "<unknown ssid>") continue
        val cur = best[name]
        if (cur == null || r.rssi > cur.rssi) best[name] = NearbyNet(name, r.rssi, r.freqMhz)
    }
    if (!connectedSsid.isNullOrEmpty() && connectedSsid != "<unknown ssid>" && connectedSsid !in best) {
        best[connectedSsid] = NearbyNet(connectedSsid, connectedRssi ?: -127, connectedFreq ?: 0)
    }
    return best.values.sortedWith(compareByDescending<NearbyNet> { it.rssi }.thenBy { it.ssid.lowercase() })
}

/** True when a network error means the process may not open sockets at all (missing INTERNET permission), not a Wi-Fi fault. */
fun isNetworkPermissionError(message: String?) = message?.contains("EPERM", ignoreCase = true) == true ||
    message?.contains("Operation not permitted", ignoreCase = true) == true

interface KeyValues {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

/** User settings for the hotspot, kept in app-private storage (the password never goes into the APK). */
class WifiConfigStore(private val kv: KeyValues) {
    private val _config = MutableStateFlow(load())
    val config: StateFlow<WifiConfig> = _config.asStateFlow()

    private fun load() = WifiConfig(
        networks = loadNets(),
        autoConnect = kv.get("auto") != "0",
        keepAwake = kv.get("awake") != "0",
        probe = kv.get("probe") != "0",
        showAtBoot = kv.get("boot") == "1",
    )

    /** Until v45 there was a single hotspot under "ssid"/"pass"; it becomes the first network. */
    private fun loadNets(): List<WifiNet> {
        val raw = kv.get("nets") ?: return kv.get("ssid")?.takeIf { it.isNotEmpty() }?.let { listOf(WifiNet(it, kv.get("pass").orEmpty())) }.orEmpty()
        return raw.lines().mapNotNull { l ->
            val p = l.split(' ').map { java.net.URLDecoder.decode(it, "UTF-8") }
            if (p[0].isEmpty()) null else WifiNet(p[0], p.getOrElse(1) { "" })
        }
    }

    fun update(new: WifiConfig) {
        val c = new.copy(networks = new.networks.map { it.copy(ssid = it.ssid.trim()) }.filter { it.ssid.isNotEmpty() }.distinctBy { it.ssid })
        kv.put("nets", c.networks.joinToString("\n") { n -> java.net.URLEncoder.encode(n.ssid, "UTF-8") + " " + java.net.URLEncoder.encode(n.password, "UTF-8") })
        kv.put("auto", if (c.autoConnect) "1" else "0"); kv.put("awake", if (c.keepAwake) "1" else "0")
        kv.put("probe", if (c.probe) "1" else "0"); kv.put("boot", if (c.showAtBoot) "1" else "0")
        _config.value = c
    }

    /** Re-read from storage (the boot receiver runs in a fresh process before the UI exists). */
    fun reload() { _config.value = load() }
}

/** Timestamped event list for the Wi-Fi debug view; first lines are pinned like the OBD log. */
class EventLog(
    private val capacity: Int = 1500,
    private val headSize: Int = 30,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val head = ArrayList<String>()
    private val q = ArrayDeque<String>()
    private var dropped = 0
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    @Synchronized
    fun add(line: String) {
        val t = clock()
        val s = "%02d:%02d:%02d %s".format((t / 3_600_000 + 2) % 24, (t / 60_000) % 60, (t / 1000) % 60, line)   // UTC+2 (SAST)
        if (head.size < headSize) head.add(s) else {
            q.addLast(s)
            while (q.size > capacity) { q.removeFirst(); dropped++ }
        }
        _version.value = _version.value + 1
    }

    @Synchronized
    fun lines(): List<String> = head + (if (dropped > 0) listOf("   ... $dropped older lines dropped ...") else emptyList()) + q.toList()

    fun exportText(): String = lines().joinToString("\n")
}
