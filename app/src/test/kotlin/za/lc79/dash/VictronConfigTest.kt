package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import za.lc79.dash.settings.VictronConfigStore
import za.lc79.dash.settings.VictronInput
import za.lc79.dash.wifi.KeyValues

class VictronConfigTest {
    private class Mem : KeyValues {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }

    @Test fun macIsNormalised() {
        assertEquals("AA:BB:CC:DD:EE:FF", VictronInput.normalizeMac("aa-bb-cc-dd-ee-ff"))
        assertEquals("AA:BB:CC:DD:EE:FF", VictronInput.normalizeMac(" AABBCCDDEEFF "))
        assertNull(VictronInput.normalizeMac("AA:BB:CC:DD:EE"))
        assertNull(VictronInput.normalizeMac("GG:BB:CC:DD:EE:FF"))
    }

    @Test fun keyIsValidated() {
        assertEquals("a0112233445566778899aabbccddeeff", VictronInput.normalizeKey("A0112233 44556677 8899AABB CCDDEEFF"))
        assertNull(VictronInput.normalizeKey("a0112233"))
        assertNull(VictronInput.normalizeKey("zz112233445566778899aabbccddeeff"))
    }

    @Test fun savedValuesSurviveARestartAndBadInputIsRefused() {
        val kv = Mem()
        val s = VictronConfigStore(kv)
        assertEquals(false, s.config.value.configured)
        assertNotNull(s.save("AA:BB:CC:DD:EE:FF", ""))
        assertNotNull(s.save("nope", "a0112233445566778899aabbccddeeff"))
        assertNotNull(s.save("AA:BB:CC:DD:EE:FF", "short"))
        assertEquals(false, s.config.value.configured)
        assertNull(s.save("aa:bb:cc:dd:ee:ff", "A0112233445566778899AABBCCDDEEFF"))
        val again = VictronConfigStore(kv).config.value
        assertEquals("AA:BB:CC:DD:EE:FF", again.mac)
        assertEquals("a0112233445566778899aabbccddeeff", again.key)
        assertNull(s.save("", ""))
        assertEquals(false, VictronConfigStore(kv).config.value.configured)
    }
}
