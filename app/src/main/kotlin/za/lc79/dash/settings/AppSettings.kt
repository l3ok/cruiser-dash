package za.lc79.dash.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import za.lc79.dash.wifi.KeyValues

enum class ThemeMode { AUTO, DAY, NIGHT }

const val MIN_BRIGHTNESS_PCT = 20

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val dayBrightnessPct: Int = 100,
    val nightBrightnessPct: Int = 25,
    /** 0 = original size, 1 = one step up (default), 2 = two steps up. */
    val textStep: Int = 1,
    /** Start the detailed trip CSV on its own when the engine runs, and stop it when the engine has been off a while. */
    val autoRecord: Boolean = true,
    /** Last known position, for working out sunrise and sunset (defaults to Johannesburg until GPS has a fix). */
    val lat: Double = -26.2,
    val lon: Double = 28.05,
) {
    val textScale: Float get() = when (textStep) { 0 -> 1.0f; 1 -> 1.12f; else -> 1.25f }
    /** Never below [MIN_BRIGHTNESS_PCT]: this radio's backlight goes fully black at very low levels and only an off/on brings it back. */
    fun brightness(night: Boolean): Float = (if (night) nightBrightnessPct else dayBrightnessPct).coerceIn(MIN_BRIGHTNESS_PCT, 100) / 100f
}

class SettingsStore(private val kv: KeyValues) {
    private val _config = MutableStateFlow(load())
    val config: StateFlow<AppSettings> = _config.asStateFlow()

    private fun load() = AppSettings(
        themeMode = kv.get("theme")?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.AUTO,
        dayBrightnessPct = kv.get("dayB")?.toIntOrNull()?.coerceIn(1, 100) ?: 100,
        nightBrightnessPct = kv.get("nightB")?.toIntOrNull()?.coerceIn(1, 100) ?: 25,
        textStep = kv.get("text")?.toIntOrNull()?.coerceIn(0, 2) ?: 1,
        autoRecord = kv.get("auto") != "0",
        lat = kv.get("lat")?.toDoubleOrNull() ?: -26.2,
        lon = kv.get("lon")?.toDoubleOrNull() ?: 28.05,
    )

    fun update(s: AppSettings) {
        kv.put("theme", s.themeMode.name); kv.put("dayB", s.dayBrightnessPct.toString()); kv.put("nightB", s.nightBrightnessPct.toString())
        kv.put("text", s.textStep.toString()); kv.put("auto", if (s.autoRecord) "1" else "0")
        kv.put("lat", s.lat.toString()); kv.put("lon", s.lon.toString())
        _config.value = s
    }

    fun edit(f: (AppSettings) -> AppSettings) = update(f(_config.value))
}
