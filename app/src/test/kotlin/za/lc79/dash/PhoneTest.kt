package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.phone.HotspotView
import za.lc79.dash.phone.Phone
import za.lc79.dash.phone.PhoneAction
import za.lc79.dash.phone.PhoneConfig
import za.lc79.dash.phone.PhoneLink
import za.lc79.dash.phone.PhonePolicy
import za.lc79.dash.phone.PhoneStore

class PhoneTest {
    private val cfg = PhoneConfig(listOf(Phone("AA:01", "Primary", "Hot A"), Phone("AA:02", "Second")))
    private val noWifi = HotspotView(wanted = false, connected = false, visible = null)
    private val hidden = HotspotView(wanted = true, connected = false, visible = emptySet())

    private fun PhonePolicy.off(t: Long, c: PhoneConfig = cfg) = decide(t, c, PhoneLink.OFF, null, false, noWifi)
    private fun PhonePolicy.on(t: Long, mac: String, h: HotspotView = noWifi, call: Boolean = false, c: PhoneConfig = cfg) = decide(t, c, PhoneLink.CONNECTED, mac, call, h)
    private fun macs(l: List<PhoneAction?>) = l.filterIsInstance<PhoneAction.Connect>().map { it.mac }

    @Test fun doesNothingWithoutPhonesOrWhenSwitchedOff() {
        assertNull(PhonePolicy().off(0, PhoneConfig()))
        assertNull(PhonePolicy().off(0, cfg.copy(autoConnect = false)))
        assertNull(PhonePolicy().on(0, "AA:09", c = PhoneConfig()))
    }

    @Test fun everyRoundStartsAtThePrimary() {
        val p = PhonePolicy()
        assertEquals(listOf("AA:01", "AA:02", "AA:01", "AA:02"), macs((0L..130_000L step 2_000).map { p.off(it) }).take(4))
    }

    @Test fun replacesALowerPriorityPhoneOnlyAfterWakingUp() {
        val p = PhonePolicy()
        assertTrue(p.on(0, "AA02") is PhoneAction.Disconnect)
        assertNull(p.off(1_000))
        assertEquals(PhoneAction.Connect("AA:01"), p.off(4_000))
        assertEquals(PhoneAction.Connect("AA:02"), p.off(26_000))                    // the primary is not here
        for (t in 30_000L..900_000L step 10_000) assertNull(p.on(t, "AA:02"))        // left alone during the drive
        p.wake()
        assertTrue(p.on(901_000, "AA:02") is PhoneAction.Disconnect)
    }

    @Test fun bouncesThePhoneWhenItsHotspotStaysHidden() {
        val p = PhonePolicy()
        assertNull(p.on(0, "AA:01", hidden)); assertNull(p.on(58_000, "AA:01", hidden))
        assertTrue(p.on(60_000, "AA:01", hidden) is PhoneAction.Disconnect)
        assertNull(p.off(62_000))
        assertEquals(PhoneAction.Connect("AA:01"), p.off(68_000))
        var n = 1
        for (t in 80_000L..3_600_000L step 2_000) if (p.on(t, "AA:01", hidden) is PhoneAction.Disconnect) n++
        assertEquals("at most three per outage", 3, n)
        p.on(3_601_000, "AA:01", hidden.copy(connected = true))
        p.on(3_602_000, "AA:01", hidden)
        assertTrue("allowed again after the hotspot has worked", p.on(3_700_000, "AA:01", hidden) is PhoneAction.Disconnect)
    }

    @Test fun neverBouncesWhenItWouldBeWrong() {
        fun quiet(h: HotspotView, mac: String = "AA:01", call: Boolean = false, c: PhoneConfig = cfg): Boolean {
            val p = PhonePolicy(); p.manual(0)
            return (0L..600_000L step 2_000).all { p.on(it, mac, h, call, c) == null }
        }
        assertTrue("in a call", quiet(hidden, call = true))
        assertTrue("hotspot is in the air", quiet(hidden.copy(visible = setOf("Hot A"))))
        assertTrue("scan gives no answer", quiet(hidden.copy(visible = null)))
        assertTrue("already online", quiet(hidden.copy(connected = true)))
        assertTrue("no hotspot linked", quiet(hidden, mac = "AA:02"))
        assertTrue("switched off", quiet(hidden, c = cfg.copy(wakeHotspot = false)))
        assertFalse(quiet(hidden))
    }

    @Test fun aCallThatEndsDoesNotTriggerAnImmediateBounce() {
        val p = PhonePolicy()
        for (t in 0L..300_000L step 2_000) assertNull(p.on(t, "AA:01", hidden, call = true))
        assertNull(p.on(302_000, "AA:01", hidden))
        assertTrue(p.on(362_000, "AA:01", hidden) is PhoneAction.Disconnect)
    }

    @Test fun manualDisconnectHoldsUntilTheNextWakeUp() {
        val p = PhonePolicy(); p.hold()
        for (t in 0L..600_000L step 10_000) assertNull(p.off(t))
        p.wake()
        assertEquals(PhoneAction.Connect("AA:01"), p.off(601_000))
    }

    @Test fun settingsSurviveARestart() {
        val m = HashMap<String, String>()
        val kv = object : za.lc79.dash.wifi.KeyValues { override fun get(key: String) = m[key]; override fun put(key: String, value: String) { m[key] = value } }
        assertEquals(PhoneConfig(), PhoneStore(kv).config.value)
        val c = PhoneConfig(listOf(Phone("AA:01", "Bok’s iPhone 11", "Bok’s iPhone"), Phone("AA:02", "Work + spare")), autoConnect = false, wakeHotspot = false)
        PhoneStore(kv).update(c)
        assertEquals(c, PhoneStore(kv).config.value)
    }
}
