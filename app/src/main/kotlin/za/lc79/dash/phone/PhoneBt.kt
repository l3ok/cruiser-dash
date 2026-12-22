package za.lc79.dash.phone

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.wifi.EventLog

/**
 * The radio's phone link (calls and music), driven the way the factory Bluetooth app (com.tw.bt) does it. The phone sits on
 * its own Bluetooth chip, which Android's Bluetooth API does not see; the vendor class android.tw.john.TWUtil does (device
 * type 8). By reflection, so on a radio without it this reports "not available" and does nothing.
 *
 * Messages: 4 = phone (arg1 0 the connected one, 1.. the paired list; obj3 address, obj4 name), 7 = link (0 off,
 * 1 connecting, 2 connected), 9 = hands-free state (2 connecting, 3 idle, 4-6 in a call), 11 = call (0 none), 65 = the
 * phone's signal (arg1) and battery (arg2).
 * Commands: 8 ask for the state, 3,x ask for phones, 6,1,address connect, 6,0 and 38,0 disconnect.
 */
class PhoneBt(val store: PhoneStore, private val hotspot: () -> HotspotView) {
    val log = EventLog(capacity = 600)
    private val _ui = MutableStateFlow(PhoneUi())
    val ui: StateFlow<PhoneUi> = _ui.asStateFlow()
    private val policy = PhonePolicy()
    private val main by lazy { Handler(Looper.getMainLooper(), Handler.Callback { onMessage(it.what, it.arg1, it.arg2, it.obj); true }) }
    private var util: Any? = null
    private var w1: java.lang.reflect.Method? = null
    private var w2: java.lang.reflect.Method? = null
    private var w3: java.lang.reflect.Method? = null
    private var w5: java.lang.reflect.Method? = null
    private var lastWake = -WAKE_GAP_MS

    private fun now() = SystemClock.elapsedRealtime()

    private fun open(): Boolean {
        if (util != null) return true
        return try {
            val int = Int::class.javaPrimitiveType
            val cls = Class.forName("android.tw.john.TWUtil")
            val u = cls.getConstructor(int).newInstance(8)
            val rc = cls.getMethod("open", ShortArray::class.java, int).invoke(u, shortArrayOf(267, 274, 513, 515, 769, 1296, -25080, -25059), 115200) as? Int ?: -1
            if (rc != 0) { fail("The radio's Bluetooth service refused the connection (code $rc)."); return false }
            w1 = cls.getMethod("write", int); w2 = cls.getMethod("write", int, int); w3 = cls.getMethod("write", int, int, int)
            w5 = cls.getMethod("write", int, int, int, Any::class.java, Any::class.java)
            cls.getMethod("start").invoke(u)
            cls.getMethod("addHandler", String::class.java, Handler::class.java).invoke(u, "CruiserDashPhone", main)
            util = u
            _ui.value = _ui.value.copy(available = true, status = "Waiting for the radio's Bluetooth to answer.")
            log.add("connected to the radio's phone Bluetooth service")
            true
        } catch (e: Throwable) {
            val t = (e as? java.lang.reflect.InvocationTargetException)?.cause ?: e
            fail("Phone Bluetooth is not available to apps on this radio: ${t.javaClass.simpleName} ${t.message.orEmpty().take(120)}")
            false
        }
    }

    private fun fail(msg: String) {
        if (_ui.value.status != msg) log.add("! $msg")
        _ui.value = _ui.value.copy(available = false, status = msg)
    }

    private fun send(m: java.lang.reflect.Method?, vararg a: Any?) {
        try { m?.invoke(util, *a) } catch (e: Throwable) { log.add("! command ${a.toList()} failed: ${((e as? java.lang.reflect.InvocationTargetException)?.cause ?: e).message}") }
    }

    fun refresh() { send(w1, 8); send(w2, 3, 3); send(w2, 3, 2) }

    private fun connect(mac: String, why: String) {
        log.add("connect ($why): ${nameOf(mac)}")
        send(w5, 6, 1, 0, mac, null)
    }
    private fun disconnect(why: String) { log.add("disconnect: $why"); send(w2, 6, 0); send(w3, 38, 0, 0) }

    private fun nameOf(mac: String) = (store.config.value.phones + _ui.value.paired).firstOrNull { macKey(it.mac) == macKey(mac) }?.name ?: mac

    fun connectNow(mac: String) {
        policy.manual(now())
        val busy = _ui.value.link == PhoneLink.CONNECTED
        if (busy) disconnect("switching phones")
        main.postDelayed({ connect(mac, "manual") }, if (busy) PhonePolicy.SETTLE_MS else 0)
    }
    fun disconnectNow() { policy.hold(); disconnect("manual; auto-connect waits for the next start") }

    /** The car woke up: start again at the primary phone. Several wake events arrive together, so only the first counts. */
    fun wake(reason: String) {
        if (now() - lastWake < WAKE_GAP_MS) return
        lastWake = now(); policy.wake(); log.add("wake event: $reason")
    }

    suspend fun run() {
        var tick = 0
        while (true) {
            if (!open()) { delay(60_000); continue }
            if (tick++ % 15 == 0) refresh()
            val u = _ui.value
            when (val a = policy.decide(now(), store.config.value, u.link, u.connected?.mac, u.inCall, hotspot())) {
                is PhoneAction.Connect -> connect(a.mac, "auto")
                is PhoneAction.Disconnect -> disconnect(a.why)
                null -> {}
            }
            delay(2_000)
        }
    }

    private fun field(o: Any?, name: String): String = try { (o?.javaClass?.getField(name)?.get(o) as? String).orEmpty().trim() } catch (_: Exception) { "" }

    private fun onMessage(what: Int, a1: Int, a2: Int, obj: Any?) {
        if (what == 4) onPhone(a1, field(obj, "obj3"), field(obj, "obj4")) else handle(what, a1, a2)
        if (what !in KNOWN && seen.add(what)) log.add("other message $what ($a1, $a2)")
    }
    private val seen = HashSet<Int>()

    internal fun onPhone(index: Int, mac: String, name: String) {
        val u = _ui.value
        val p = Phone(mac, name.ifEmpty { mac })
        _ui.value = when {
            index == 0 -> if (mac.isEmpty()) u else u.copy(connected = p, status = "")
            mac.isEmpty() -> u
            else -> {
                val list = (if (index == 1) emptyList() else u.paired).filterNot { macKey(it.mac) == macKey(mac) } + p
                u.copy(paired = list, status = "", connected = if (index == 1 && u.link == PhoneLink.CONNECTED && u.connected == null) p else u.connected)
            }
        }
        if (index == 0 && mac.isNotEmpty() && u.connected?.mac != mac) log.add("connected phone: ${p.name}")
    }

    internal fun handle(what: Int, a1: Int, a2: Int = 0) {
        val link = when {
            what == 7 -> when (a1) { 2 -> PhoneLink.CONNECTED; 1 -> PhoneLink.CONNECTING; else -> PhoneLink.OFF }
            what == 9 -> when (a1) { in 3..6 -> PhoneLink.CONNECTED; 2 -> PhoneLink.CONNECTING; else -> PhoneLink.OFF }
            what == 65 -> {
                val pct = batteryPercent(a2)
                if (pct != _ui.value.batteryPct) log.add("phone battery: $pct% (reported $a2, signal $a1)")
                _ui.value = _ui.value.copy(batteryPct = pct); return
            }
            what == 11 -> { _ui.value = _ui.value.copy(inCall = a1 != 0); return }
            else -> return
        }
        val u = _ui.value
        if (link != u.link) { log.add("phone link: $link"); if (link == PhoneLink.CONNECTED) send(w2, 3, 1) }
        _ui.value = u.copy(
            link = link, status = "", connected = if (link == PhoneLink.OFF) null else u.connected, batteryPct = if (link == PhoneLink.OFF) null else u.batteryPct,
            inCall = if (what == 9) a1 in 4..6 else if (link == PhoneLink.CONNECTED) u.inCall else false,
        )
    }

    fun exportText(): String {
        val u = _ui.value
        return "Phone Bluetooth: ${u.link} connected=${u.connected?.name} inCall=${u.inCall} available=${u.available} battery=${u.batteryPct} ${u.status}\n" +
            "paired: ${u.paired.joinToString { it.name }}\npriority: ${store.config.value.phones.joinToString { "${it.name} -> ${it.ssid.ifEmpty { "no hotspot" }}" }}\n\n" + log.exportText()
    }

    private companion object { const val WAKE_GAP_MS = 60_000L; val KNOWN = setOf(4, 7, 9, 11, 65) }
}
