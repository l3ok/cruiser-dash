package za.lc79.dash.wifi

enum class WifiAction { ENABLE_WIFI, SCAN, CONNECT }

/**
 * Decides when to nudge the radio. Pure logic (no Android classes) so it can be tested.
 *
 * Why the cadence: Android throttles app-triggered scans to about 4 per 2 minutes, and an iPhone hotspot that has
 * gone to sleep will not appear in scans at all until the phone's Personal Hotspot screen is opened. So we scan
 * about every 30 s, and connect quickly (every 15 s) once the hotspot is visible, backing off when it is not.
 */
class ReconnectPolicy {
    private var lastConnect = -1_000_000L
    private var lastScan = -1_000_000L
    private var lastEnable = -1_000_000L
    private var attempts = 0

    fun onConnected() { attempts = 0 }

    fun decide(
        now: Long, configured: Boolean, autoConnect: Boolean, wifiEnabled: Boolean,
        connected: Boolean, visible: Boolean?,
    ): List<WifiAction> {
        if (!configured || !autoConnect) return emptyList()
        if (connected) { attempts = 0; return emptyList() }
        if (!wifiEnabled) {
            if (now - lastEnable < 10_000) return emptyList()
            lastEnable = now
            return listOf(WifiAction.ENABLE_WIFI)
        }
        val out = ArrayList<WifiAction>()
        if (now - lastScan >= 30_000) { lastScan = now; out += WifiAction.SCAN }
        val gap = when {
            visible == true -> 15_000L                                       // it is there: keep trying
            attempts < 3 -> 20_000L                                           // unknown/hidden: a few quick tries
            else -> 60_000L                                                   // then settle to once a minute
        }
        if (now - lastConnect >= gap) { lastConnect = now; attempts++; out += WifiAction.CONNECT }
        return out
    }
}
