package za.lc79.dash.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.data.VictronDecoder
import za.lc79.dash.wifi.KeyValues

/** The SmartShunt's Bluetooth address and Instant Readout encryption key, typed into Settings and kept in app-private storage. */
data class VictronConfig(val mac: String = "", val key: String = "") {
    val configured get() = mac.isNotEmpty() && key.isNotEmpty()
}

object VictronInput {
    /** "aa-bb-cc-dd-ee-ff", "AABBCCDDEEFF" ... -> "AA:BB:CC:DD:EE:FF", or null when it is not 12 hex digits. */
    fun normalizeMac(s: String): String? {
        val hex = s.filter { it.isLetterOrDigit() }.uppercase()
        if (hex.length != 12 || !hex.all { it in '0'..'9' || it in 'A'..'F' }) return null
        return hex.chunked(2).joinToString(":")
    }

    /** 32 hex digits (spaces ignored) -> lower-case key, or null. */
    fun normalizeKey(s: String): String? {
        val k = s.filter { !it.isWhitespace() }.lowercase()
        return if (VictronDecoder.parseKey(k) != null) k else null
    }
}

class VictronConfigStore(private val kv: KeyValues) {
    private val _config = MutableStateFlow(VictronConfig(kv.get("mac") ?: "", kv.get("key") ?: ""))
    val config: StateFlow<VictronConfig> = _config.asStateFlow()

    /** Validates and saves. Returns an error message for the screen, or null when saved (both empty clears it). */
    fun save(macIn: String, keyIn: String): String? {
        if (macIn.isBlank() && keyIn.isBlank()) { kv.put("mac", ""); kv.put("key", ""); _config.value = VictronConfig(); return null }
        if (macIn.isBlank() || keyIn.isBlank()) return "Enter both the MAC address and the key."
        val mac = VictronInput.normalizeMac(macIn) ?: return "The MAC address must be 12 hex digits, like AA:BB:CC:DD:EE:FF."
        val key = VictronInput.normalizeKey(keyIn) ?: return "The key must be 32 hex digits (0-9 and a-f)."
        kv.put("mac", mac); kv.put("key", key)
        _config.value = VictronConfig(mac, key)
        return null
    }
}
