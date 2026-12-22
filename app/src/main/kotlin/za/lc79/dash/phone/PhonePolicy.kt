package za.lc79.dash.phone

sealed class PhoneAction {
    data class Connect(val mac: String) : PhoneAction()
    data class Disconnect(val why: String) : PhoneAction()
}

/** What the Wi-Fi side knows. [visible] = hotspot names in the latest scan, null when scanning gives no answer. */
data class HotspotView(val wanted: Boolean, val connected: Boolean, val visible: Set<String>?)

/**
 * Decides which phone to connect and when to bounce the link to wake a hidden hotspot. Pure logic, so it can be tested.
 *
 * Priority: every round of attempts starts at the primary phone. A connected lower-priority phone is only replaced right
 * after the car wakes up ([wake]), not in the middle of a drive, because there is no way to see whether the primary is near.
 * Hotspot: the phone's own automation switches the hotspot on when it connects to the car, so when the linked hotspot is
 * not in the air the link is dropped and made again. Never during a call, and at most [MAX_BOUNCES] times per outage.
 */
class PhonePolicy {
    private var next = 0
    private var nextTryAt = 0L
    private var preferTop = true
    private var held = false
    private var reconnect: String? = null
    private var connectedKey: String? = null
    private var connectedSince = 0L
    private var hiddenSince = -1L
    private var bounces = 0
    private var lastBounce = -BOUNCE_GAP_MS
    private var connectingSince = -1L

    fun wake() { held = false; preferTop = true; next = 0; nextTryAt = 0; bounces = 0 }
    /** The user disconnected: leave the phone alone until the next wake-up or manual connect. */
    fun hold() { held = true; reconnect = null }
    /** The user picked a phone: keep it, even if it is not the primary. */
    fun manual(now: Long) { held = false; preferTop = false; reconnect = null; next = 0; nextTryAt = now + TRY_MS }

    fun decide(now: Long, cfg: PhoneConfig, link: PhoneLink, connected: String?, inCall: Boolean, hotspot: HotspotView): PhoneAction? {
        if (hotspot.connected) bounces = 0
        val key = connected?.takeIf { link == PhoneLink.CONNECTED }?.let(::macKey)
        if (key != connectedKey) { connectedKey = key; connectedSince = now; hiddenSince = -1 }
        connectingSince = if (link != PhoneLink.CONNECTING) -1 else if (connectingSince < 0) now else connectingSince
        if (cfg.phones.isEmpty() || !cfg.autoConnect || held || inCall) { hiddenSince = -1; return null }

        if (link == PhoneLink.CONNECTED) {
            if (key == null) return null                                   // connected, but the radio has not said to whom yet
            val i = cfg.phones.indexOfFirst { macKey(it.mac) == key }
            next = 0
            if (i == 0) preferTop = false
            if (preferTop) {
                preferTop = false; nextTryAt = now + SETTLE_MS
                return PhoneAction.Disconnect("trying the primary phone first")
            }
            return bounce(now, cfg, cfg.phones.getOrNull(i), hotspot)
        }
        if (now < nextTryAt) return null
        if (connectingSince >= 0 && now - connectingSince < TRY_MS) return null
        reconnect?.let { reconnect = null; nextTryAt = now + TRY_MS; return PhoneAction.Connect(it) }
        if (next >= cfg.phones.size) next = 0
        val p = cfg.phones[next++]
        nextTryAt = now + if (next >= cfg.phones.size) ROUND_GAP_MS else TRY_MS
        preferTop = false
        return PhoneAction.Connect(p.mac)
    }

    private fun bounce(now: Long, cfg: PhoneConfig, p: Phone?, h: HotspotView): PhoneAction? {
        val hidden = cfg.wakeHotspot && p != null && p.ssid.isNotEmpty() && h.wanted && !h.connected && h.visible != null && p.ssid !in h.visible
        if (!hidden) { hiddenSince = -1; return null }
        if (hiddenSince < 0) hiddenSince = now
        if (now - connectedSince < HIDDEN_MS || now - hiddenSince < HIDDEN_MS || bounces >= MAX_BOUNCES || now - lastBounce < BOUNCE_GAP_MS) return null
        bounces++; lastBounce = now; reconnect = p!!.mac; nextTryAt = now + OFF_MS
        return PhoneAction.Disconnect("hotspot '${p.ssid}' is hidden: reconnecting ${p.name} so its automation turns it on ($bounces of $MAX_BOUNCES)")
    }

    companion object {
        const val TRY_MS = 20_000L
        const val ROUND_GAP_MS = 45_000L
        const val SETTLE_MS = 3_000L
        const val OFF_MS = 8_000L
        const val HIDDEN_MS = 60_000L
        const val BOUNCE_GAP_MS = 180_000L
        const val MAX_BOUNCES = 3
    }
}
