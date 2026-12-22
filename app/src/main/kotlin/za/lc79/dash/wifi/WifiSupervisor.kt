package za.lc79.dash.wifi

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.net.NetworkRequest
import android.net.wifi.SupplicantState
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Watches the head unit's Wi-Fi, records a timeline of everything that happens around a drop, and keeps trying to
 * rejoin the hotspot.
 *
 * Joining: the app targets API 28 on purpose, because Android 10+ only lets apps targeting 28 or lower add and
 * enable networks directly (addNetwork/enableNetwork/reconnect). If the firmware refuses that, it falls back to a
 * network suggestion (needs a one-time approval notification).
 *
 * Limit: an iPhone hotspot that has gone to sleep does not advertise at all. The log says so ("hotspot not visible");
 * the radio then joins within seconds of the phone's Personal Hotspot screen being opened.
 */
@Suppress("DEPRECATION")
class WifiSupervisor(private val app: Context, val store: WifiConfigStore) {
    val log = EventLog()
    private val wm = app.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val cm = app.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val policy = ReconnectPolicy()
    private val _ui = MutableStateFlow(WifiUi())
    val ui: StateFlow<WifiUi> = _ui.asStateFlow()
    private val _nearby = MutableStateFlow<List<NearbyNet>>(emptyList())
    /** Networks from the latest scan, for the hotspot picker. */
    val nearby: StateFlow<List<NearbyNet>> = _nearby.asStateFlow()

    private var started = false
    private var wifiNet: Network? = null
    private var visible: Boolean? = null
    private var visibleInfo = ""
    private var wasUp = false
    private var upSince = 0L
    private var drops = 0
    private var dropAt = 0L
    private var lastCause = ""
    private var lastRssi: Int? = null
    private var lastFreq: Int? = null
    private var lastLink: Int? = null
    private var lastLoggedRssi: Int? = null
    private var validated: Boolean? = null
    private var probeOk: Boolean? = null
    private var ip: String? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var legacyId = -1
    private var legacyKey = ""
    private var refusedKey: String? = null
    private var legacyRefusedNote = ""
    private var probeBlockedUntil = 0L
    private var lastProbeFailLog = 0L
    private var suggestedKey = ""
    private var lastScanLine = ""
    /** The hotspot of the phone that is connected over Bluetooth; it goes before the saved priority. */
    @Volatile var linkedSsid: () -> String? = { null }
    @Volatile private var target: WifiNet? = null
    @Volatile private var levels: Map<String, Int>? = null
    private var attempt = 0
    private var failures = 0
    private val failingUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var lastBetterScan = 0L
    private val lastUpgrade = HashMap<String, Long>()

    /** Names in the latest scan; null when scanning gives no answer (never scanned, no permission, location off). */
    val visibleSsids: Set<String>? get() = levels?.keys

    /** An empty scan only means "nothing in the air" (common far from town) when Android lets this app see results. */
    private fun canScan(): Boolean {
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
        return app.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            (Build.VERSION.SDK_INT < 28 || lm?.isLocationEnabled == true)
    }

    private fun failing() = failingUntil.filterValues { it > now() }.keys
    private fun order() = networkOrder(store.config.value.networks, linkedSsid())
    private fun retarget(): WifiNet? {
        val t = chooseNetwork(order(), levels?.keys.orEmpty(), failing(), attempt)
        if (t?.ssid != target?.ssid && t != null) log.add("target network: '${t.ssid}'")
        target = t
        visible = t?.let { n -> levels?.containsKey(n.ssid) }
        return t
    }

    private fun now() = SystemClock.elapsedRealtime()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                WifiManager.WIFI_STATE_CHANGED_ACTION ->
                    log.add("radio: " + radioName(i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1)))
                WifiManager.SUPPLICANT_STATE_CHANGED_ACTION -> {
                    val st = i.getParcelableExtra<SupplicantState>(WifiManager.EXTRA_NEW_STATE)
                    val err = i.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, -1)
                    log.add("supplicant: $st" + if (err == WifiManager.ERROR_AUTHENTICATING) "  (AUTHENTICATION ERROR: wrong password?)" else "")
                }
                WifiManager.NETWORK_STATE_CHANGED_ACTION -> {
                    val ni = i.getParcelableExtra<NetworkInfo>(WifiManager.EXTRA_NETWORK_INFO)
                    val why = ni?.reason?.let { " reason=$it" } ?: ""
                    log.add("link: ${ni?.detailedState}$why bssid=${i.getStringExtra(WifiManager.EXTRA_BSSID) ?: "-"}")
                }
                WifiManager.RSSI_CHANGED_ACTION -> {
                    val r = i.getIntExtra(WifiManager.EXTRA_NEW_RSSI, 0)
                    if (abs(r - (lastLoggedRssi ?: -999)) >= 6) { lastLoggedRssi = r; log.add("signal $r dBm") }
                }
                WifiManager.SCAN_RESULTS_AVAILABLE_ACTION -> onScanResults()
            }
            refresh()
        }
    }

    private fun radioName(s: Int) = when (s) {
        WifiManager.WIFI_STATE_DISABLED -> "OFF"
        WifiManager.WIFI_STATE_DISABLING -> "turning off"
        WifiManager.WIFI_STATE_ENABLED -> "ON"
        WifiManager.WIFI_STATE_ENABLING -> "turning on"
        else -> "unknown($s)"
    }

    @Synchronized
    fun start(scope: CoroutineScope) {
        if (started) return
        started = true
        log.add("Wi-Fi supervisor started: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), app targetSdk ${app.applicationInfo.targetSdkVersion}")
        val inet = app.checkSelfPermission(android.Manifest.permission.INTERNET) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val loc = app.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        log.add("permissions: INTERNET granted=$inet, FINE_LOCATION granted=$loc, build=${Build.DISPLAY}")
        val cfg = store.config.value
        log.add("config: networks=${cfg.networks.map { it.ssid }} auto-connect=${cfg.autoConnect} keep-awake=${cfg.keepAwake} probe=${cfg.probe}")
        val f = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(WifiManager.RSSI_CHANGED_ACTION)
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        }
        app.applicationContext.registerReceiver(receiver, f)
        try {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) { wifiNet = network; log.add("network available"); refresh() }
                    override fun onLost(network: Network) {
                        if (wifiNet == network) wifiNet = null
                        validated = null; probeOk = null; ip = null
                        log.add("network LOST"); refresh()
                    }
                    override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                        val v = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        if (v != validated) {
                            validated = v
                            log.add("capabilities: internet=${c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)} validated=$v")
                            refresh()
                        }
                    }
                    override fun onLinkPropertiesChanged(network: Network, lp: android.net.LinkProperties) {
                        val v4 = lp.linkAddresses.map { it.address }.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress
                        if (v4 != ip) {
                            ip = v4
                            log.add("ip=$v4 gateway=${lp.routes.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress} dns=${lp.dnsServers.joinToString { it.hostAddress ?: "" }}")
                            refresh()
                        }
                    }
                },
            )
        } catch (e: Exception) { log.add("! network callback failed: ${e.message}") }
        scope.launch(Dispatchers.Default) { controlLoop() }
        scope.launch(Dispatchers.IO) { probeLoop() }
    }

    // ------------------------------------------------------------------------------------------ state
    @Synchronized
    private fun refresh() {
        val cfg = store.config.value
        val enabled = try { wm.isWifiEnabled } catch (_: Exception) { true }
        val ci = try { wm.connectionInfo } catch (_: SecurityException) { null }
        val sup = ci?.supplicantState
        val raw = ci?.ssid?.trim('"') ?: ""
        val any = sup == SupplicantState.COMPLETED && raw.isNotEmpty() && raw != "<unknown ssid>"
        val known = if (any) cfg.networks.firstOrNull { it.ssid == raw } else null
        if (known != null) target = known
        val want = target?.ssid.orEmpty()
        val connecting = sup == SupplicantState.ASSOCIATING || sup == SupplicantState.ASSOCIATED ||
            sup == SupplicantState.AUTHENTICATING || sup == SupplicantState.FOUR_WAY_HANDSHAKE ||
            sup == SupplicantState.GROUP_HANDSHAKE
        val up = enabled && any && (known != null || cfg.networks.isEmpty())
        val phase = when {
            !enabled -> WifiPhase.OFF
            up -> WifiPhase.CONNECTED
            cfg.networks.isEmpty() -> WifiPhase.NOT_CONFIGURED
            connecting -> WifiPhase.CONNECTING
            visible == true -> WifiPhase.DISCONNECTED_VISIBLE
            visible == false -> WifiPhase.DISCONNECTED_HIDDEN
            else -> WifiPhase.DISCONNECTED
        }
        if (up) {
            lastRssi = ci?.rssi; lastFreq = ci?.frequency; lastLink = ci?.linkSpeed
        }
        if (up && !wasUp) {
            wasUp = true; upSince = now(); policy.onConnected(); failures = 0; failingUntil.remove(raw)
            val note = if (dropAt != 0L) " (was down ${(now() - dropAt) / 1000}s)" else ""
            log.add("CONNECTED to '$raw' bssid=${ci?.bssid} signal=${ci?.rssi} dBm ${ci?.frequency} MHz link=${ci?.linkSpeed} Mbps$note")
        } else if (!up && wasUp) {
            wasUp = false; drops++; dropAt = now()
            lastCause = "waiting for the next scan to tell whether the hotspot is still advertising"
            log.add(
                "DROP #$drops after ${(now() - upSince) / 60_000}m${(now() - upSince) / 1000 % 60}s connected. " +
                    "Last signal=${lastRssi} dBm ${lastFreq} MHz link=${lastLink} Mbps internet(validated=$validated probe=$probeOk) ip=$ip supplicant=$sup",
            )
        }
        _ui.value = WifiUi(
            phase = phase, ssid = if (any) raw else want,
            rssi = if (up) ci?.rssi else null, freqMhz = if (up) ci?.frequency else null, linkMbps = if (up) ci?.linkSpeed else null,
            ip = ip, internetOk = if (up) (probeOk ?: validated) else null,   // probe unavailable -> Android's validation
            connectedSinceMs = if (up) upSince else 0, drops = drops, lastCause = lastCause,
            note = when {
                sup == SupplicantState.COMPLETED && raw == "<unknown ssid>" -> "SSID hidden: needs location permission and Location ON"
                any && !up && cfg.networks.isNotEmpty() -> "connected to another network: '$raw'"
                visible == true && !up -> "'$want' visible ($visibleInfo)"
                visible == false && !up && want.isNotEmpty() -> "'$want' NOT visible: open Personal Hotspot on the phone"
                legacyRefusedNote.isNotEmpty() -> legacyRefusedNote
                else -> ""
            },
        )
    }

    /** Re-reads the scan cache (instant) and publishes it for the picker; also asks for a fresh scan. */
    @SuppressLint("MissingPermission")
    fun refreshNearby(scan: Boolean = true) {
        val res = try { wm.scanResults } catch (_: SecurityException) { emptyList() }
        val ci = try { wm.connectionInfo } catch (_: SecurityException) { null }
        val cur = ci?.ssid?.trim('"')?.takeIf { ci.supplicantState == SupplicantState.COMPLETED }
        _nearby.value = nearbyFrom(res.map { RawScan(it.SSID, it.level, it.frequency) }, cur, ci?.rssi, ci?.frequency)
        if (scan) scanNow(quiet = true)
    }

    @SuppressLint("MissingPermission")
    private fun onScanResults() {
        val cfg = store.config.value
        val res = try { wm.scanResults } catch (_: SecurityException) { emptyList() }
        _nearby.value = nearbyFrom(res.map { RawScan(it.SSID, it.level, it.frequency) }, _ui.value.ssid.takeIf { _ui.value.phase == WifiPhase.CONNECTED }, _ui.value.rssi, _ui.value.freqMhz)
        levels = if (res.isEmpty() && !canScan()) null else res.filter { !it.SSID.isNullOrEmpty() }.groupBy { it.SSID }.mapValues { (_, v) -> v.maxOf { it.level } }
        if (res.isEmpty() && cfg.networks.isNotEmpty()) {
            val line = "scan: 0 results (location permission off, Location services off, or throttled)"
            if (line != lastScanLine) { lastScanLine = line; log.add(line) }
        }
        if (cfg.networks.isEmpty() || levels == null) return
        if (_ui.value.phase != WifiPhase.CONNECTED) retarget()
        val want = target?.ssid ?: return
        val hit = res.filter { it.SSID == want }.maxByOrNull { it.level }
        val nowVisible = hit != null
        val info = if (hit != null) "${hit.level} dBm ${hit.frequency} MHz ${hit.BSSID}" else ""
        val line = "scan: ${res.size} networks, '$want' ${if (hit != null) "VISIBLE ($info)" else "NOT visible"}"
        if (nowVisible != visible || line != lastScanLine && (nowVisible || visible != false)) { log.add(line) }
        lastScanLine = line
        visible = nowVisible; visibleInfo = info
        if (dropAt != 0L && !wasUp && now() - dropAt < 180_000) {
            lastCause = if (nowVisible) "hotspot is still advertising ($info) but the radio did not rejoin: Wi-Fi/DHCP/saved-network trouble on the radio side"
            else "hotspot is NOT advertising: the phone's hotspot went to sleep or was turned off (open Personal Hotspot on the phone)"
        }
    }

    // ------------------------------------------------------------------------------------------ control
    private suspend fun controlLoop() {
        while (true) {
            try {
                refresh()
                val cfg = store.config.value
                val st = _ui.value
                val enabled = try { wm.isWifiEnabled } catch (_: Exception) { true }
                updateLock(cfg.keepAwake)
                for (a in policy.decide(now(), cfg.networks.isNotEmpty(), cfg.autoConnect, enabled, st.phase == WifiPhase.CONNECTED, visible)) {
                    when (a) {
                        WifiAction.ENABLE_WIFI -> {
                            val r = try { wm.setWifiEnabled(true) } catch (e: Exception) { false }
                            log.add("Wi-Fi was off: setWifiEnabled(true) -> $r")
                        }
                        WifiAction.SCAN -> scanNow(quiet = true)
                        WifiAction.CONNECT -> {
                            val t = retarget()
                            if (visible == true && t != null) {
                                // Seen but it will not join (wrong password?): let the next network have a turn.
                                if (++failures > 3) { failingUntil[t.ssid] = now() + 300_000; failures = 0; log.add("'${t.ssid}' does not join; skipping it for 5 minutes"); retarget() }
                            }
                            connectTo(target, "auto")
                            if (visible != true) attempt++
                        }
                    }
                }
                if (st.phase == WifiPhase.CONNECTED && cfg.autoConnect) upgrade(st.ssid)
            } catch (e: Exception) {
                log.add("! control loop error: ${e.javaClass.simpleName}: ${e.message}")
            }
            delay(2_000)
        }
    }

    /** On a lower-priority network: look around now and then, and move up when a better one is clearly in range. */
    private fun upgrade(current: String) {
        val better = order().takeWhile { it.ssid != current }
        if (better.isEmpty() || order().none { it.ssid == current }) return
        if (now() - lastBetterScan >= 90_000) { lastBetterScan = now(); scanNow(quiet = true); return }
        val skip = failing()
        val t = better.firstOrNull { (levels?.get(it.ssid) ?: -127) >= -72 && it.ssid !in skip && now() - (lastUpgrade[it.ssid] ?: -600_000L) >= 600_000L } ?: return
        lastUpgrade[t.ssid] = now()
        log.add("'${t.ssid}' has priority over '$current' and is in range: switching")
        target = t
        connectTo(t, "priority")
    }

    fun scanNow(quiet: Boolean = false) {
        val ok = try { wm.startScan() } catch (e: SecurityException) { false }
        if (!quiet || !ok) log.add("startScan() -> $ok" + if (!ok) " (throttled or not allowed)" else "")
    }

    @Suppress("DEPRECATION")
    fun connectNow(reason: String = "manual") {
        if (_ui.value.phase == WifiPhase.CONNECTED && reason != "manual") return
        if (reason == "manual") { failingUntil.clear(); failures = 0 }
        connectTo(retarget(), reason)
    }

    private fun connectTo(cfg: WifiNet?, reason: String) {
        if (cfg == null) { log.add("connect ($reason): no network saved"); return }
        if (cfg.password.isEmpty()) { log.add("connect ($reason): no password set for '${cfg.ssid}'"); return }
        val key = cfg.ssid + "\u0000" + cfg.password
        if (key != legacyKey) { legacyId = -1 }
        if (reason == "manual") refusedKey = null                    // the user may just have forgotten the saved copy
        if (refusedKey != key) {
            val id = ensureLegacyNetwork(cfg, key)
            if (id >= 0) {
                legacyRefusedNote = ""
                val en = wm.enableNetwork(id, true)
                val rc = wm.reconnect()
                log.add("connect ($reason) '${cfg.ssid}': enableNetwork($id)=$en reconnect()=$rc")
                return
            }
            refusedKey = key
            legacyRefusedNote = "app cannot manage the radio's saved copy of this hotspot: in the radio's Wi-Fi settings FORGET it, then tap CONNECT NOW"
        }
        suggest(cfg, key)
    }

    @Suppress("DEPRECATION")
    private fun ensureLegacyNetwork(cfg: WifiNet, key: String): Int {
        val quoted = "\"${cfg.ssid}\""
        val mine = try { wm.configuredNetworks } catch (_: SecurityException) { null }
        if (key == legacyKey && legacyId >= 0 && mine?.any { it.networkId == legacyId } != false) return legacyId
        val conf = WifiConfiguration().apply {
            SSID = quoted
            preSharedKey = "\"${cfg.password}\""
            allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK)
            status = WifiConfiguration.Status.ENABLED
        }
        val existing = mine?.firstOrNull { it.SSID == quoted }
        if (existing != null) {
            conf.networkId = existing.networkId
            val r = wm.updateNetwork(conf)
            log.add("updateNetwork('${cfg.ssid}') -> $r")
            if (r >= 0) { wm.saveConfiguration(); legacyId = r; legacyKey = key; return r }
        }
        val id = wm.addNetwork(conf)
        log.add(
            "addNetwork('${cfg.ssid}') -> $id" + if (id < 0) {
                "  (refused. Most likely the radio already has this hotspot saved from Settings, and Android 10 only lets an app change " +
                    "networks it created itself. Fix: FORGET the hotspot in the radio's Wi-Fi settings, then tap CONNECT NOW. Meanwhile trying a network suggestion)"
            } else "",
        )
        if (id >= 0) { wm.saveConfiguration(); legacyId = id; legacyKey = key }
        return id
    }

    private fun suggest(cfg: WifiNet, key: String) {
        if (Build.VERSION.SDK_INT < 29) { log.add("no way to add networks on this Android version"); return }
        if (suggestedKey == key) return
        try {
            val s = WifiNetworkSuggestion.Builder().setSsid(cfg.ssid).setWpa2Passphrase(cfg.password).build()
            wm.removeNetworkSuggestions(emptyList())
            val st = wm.addNetworkSuggestions(listOf(s))
            log.add("addNetworkSuggestions -> $st (0 = accepted; approve the 'allow suggestions' notification if one appears)")
            suggestedKey = key
        } catch (e: Exception) {
            log.add("! network suggestion failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun updateLock(keepAwake: Boolean) {
        if (keepAwake && wifiLock == null) {
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lc79-wifi").also { it.acquire() }
            log.add("Wi-Fi lock acquired (keep radio awake)")
        } else if (!keepAwake && wifiLock != null) {
            try { wifiLock?.release() } catch (_: Exception) {}
            wifiLock = null; log.add("Wi-Fi lock released")
        }
    }

    // ------------------------------------------------------------------------------------------ keepalive probe
    private suspend fun probeLoop() {
        while (true) {
            delay(30_000)
            val net = wifiNet
            if (!store.config.value.probe || net == null || _ui.value.phase != WifiPhase.CONNECTED) continue
            if (now() < probeBlockedUntil) continue
            val t0 = now()
            val (ok, err) = withContext(Dispatchers.IO) {
                try {
                    val c = net.openConnection(URL("https://connectivitycheck.gstatic.com/generate_204")) as HttpURLConnection
                    c.connectTimeout = 5_000; c.readTimeout = 5_000; c.instanceFollowRedirects = false
                    val code = c.responseCode; c.disconnect()
                    (code == 204) to (if (code == 204) "" else "HTTP $code")
                } catch (e: Exception) { false to "${e.javaClass.simpleName}: ${e.message}" }
            }
            if (!ok && isNetworkPermissionError(err)) {
                // Not a Wi-Fi fault: this process cannot open sockets at all. Use Android's own internet check instead.
                val inet = app.checkSelfPermission(android.Manifest.permission.INTERNET) == android.content.pm.PackageManager.PERMISSION_GRANTED
                log.add(
                    "internet probe UNAVAILABLE: this app cannot open network sockets (EPERM; INTERNET granted per Android=$inet). " +
                        "Restart the radio, or uninstall and reinstall the app. Using Android's own internet check meanwhile (validated=$validated)",
                )
                probeOk = null
                probeBlockedUntil = now() + 600_000
                refresh()
                continue
            }
            if (ok != probeOk) { log.add("internet probe: ${if (ok) "OK" else "FAILED ($err)"} in ${now() - t0} ms"); lastProbeFailLog = now() }
            else if (!ok && now() - lastProbeFailLog >= 600_000) { log.add("internet probe still failing ($err)"); lastProbeFailLog = now() }
            probeOk = ok
            refresh()
        }
    }

    fun exportText(): String {
        val u = _ui.value
        return "Wi-Fi: ${u.phase} ssid=${u.ssid} drops=${u.drops} lastCause=${u.lastCause}\n\n" + log.exportText()
    }
}
