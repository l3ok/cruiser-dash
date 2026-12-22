package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Test
import za.lc79.dash.settings.DistUnit
import za.lc79.dash.settings.EconUnit
import za.lc79.dash.settings.PressUnit
import za.lc79.dash.settings.SettingsStore
import za.lc79.dash.settings.TempUnit
import za.lc79.dash.settings.Units

class UnitsTest {
    private val imperial = Units(DistUnit.MI, TempUnit.F, PressUnit.PSI, EconUnit.MPG)

    @Test fun metricIsTheDefaultAndUnchanged() {
        val u = Units()
        assertEquals("103", u.dist(103)); assertEquals("74", u.temp(74)); assertEquals("48", u.boost(48)); assertEquals("67.2", u.rail(67.2f)); assertEquals("11.6", u.econ(11.6f))
        assertEquals(listOf("km", "km/h", "°C", "kPa", "MPa", "L/100"), listOf(u.distUnit, u.speedUnit, u.tempUnit, u.pressUnit, u.railUnit, u.econUnit))
    }

    @Test fun converts() {
        assertEquals("62", imperial.dist(100)); assertEquals("212", imperial.temp(100)); assertEquals("14.5", imperial.boost(100)); assertEquals("9747", imperial.rail(67.2f)); assertEquals("28.2", imperial.econ(10f))
        val bar = Units(press = PressUnit.BAR, econ = EconUnit.KML)
        assertEquals("1.28", bar.boost(128)); assertEquals("672", bar.rail(67.2f)); assertEquals("10.0", bar.econ(10f))
    }

    @Test fun missingAndZeroValuesDoNotBreak() {
        assertEquals("--", imperial.dist(null)); assertEquals("--", imperial.temp(null)); assertEquals("--", imperial.econ(null))
        assertEquals("--", imperial.econ(0f)); assertEquals("--", Units(econ = EconUnit.KML).econ(0f)); assertEquals("0.0", Units().econ(0f))
    }

    @Test fun choiceIsSaved() {
        val m = HashMap<String, String>()
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String) = m[key]; override fun put(key: String, value: String) { m[key] = value } }
        assertEquals(Units(), SettingsStore(kv).config.value.units)
        SettingsStore(kv).edit { it.copy(units = imperial) }
        assertEquals(imperial, SettingsStore(kv).config.value.units)
    }
}
