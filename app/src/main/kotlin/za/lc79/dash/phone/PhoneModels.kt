package za.lc79.dash.phone

import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.wifi.KeyValues

/** A phone the app looks after. [ssid] is the hotspot that this phone provides ("" = none linked). */
data class Phone(val mac: String, val name: String, val ssid: String = "")

/** [phones] is in priority order: the first one is the primary phone. */
data class PhoneConfig(val phones: List<Phone> = emptyList(), val autoConnect: Boolean = true, val wakeHotspot: Boolean = true)

/** Radios write addresses with or without colons; compare them without. */
fun macKey(mac: String) = mac.filter { it.isLetterOrDigit() }.uppercase()

class PhoneStore(private val kv: KeyValues) {
    private val _config = MutableStateFlow(load())
    val config: StateFlow<PhoneConfig> = _config.asStateFlow()

    private fun load() = PhoneConfig(
        phones = kv.get("phones").orEmpty().lines().mapNotNull { l ->
            val p = l.split(' ').map { URLDecoder.decode(it, "UTF-8") }
            if (p[0].isBlank()) null else Phone(p[0], p.getOrElse(1) { "" }, p.getOrElse(2) { "" })
        },
        autoConnect = kv.get("auto") != "0", wakeHotspot = kv.get("wake") != "0",
    )

    fun update(c: PhoneConfig) {
        kv.put("phones", c.phones.joinToString("\n") { p -> listOf(p.mac, p.name, p.ssid).joinToString(" ") { URLEncoder.encode(it, "UTF-8") } })
        kv.put("auto", if (c.autoConnect) "1" else "0"); kv.put("wake", if (c.wakeHotspot) "1" else "0")
        _config.value = c
    }
}

enum class PhoneLink { OFF, CONNECTING, CONNECTED }

data class PhoneUi(
    val available: Boolean = false, val status: String = "Not started.", val link: PhoneLink = PhoneLink.OFF,
    val connected: Phone? = null, val inCall: Boolean = false, val paired: List<Phone> = emptyList(),
    /** Percent; null until the phone has reported it. */
    val batteryPct: Int? = null,
)

/** Phones report their battery to a hands-free unit in six steps, 0 to 5; anything above that is taken as a percentage. */
fun batteryPercent(raw: Int): Int? = when (raw) { in 0..5 -> raw * 20; in 6..100 -> raw; else -> null }
