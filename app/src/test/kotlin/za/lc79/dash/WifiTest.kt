package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.wifi.EventLog
import za.lc79.dash.wifi.KeyValues
import za.lc79.dash.wifi.ReconnectPolicy
import za.lc79.dash.wifi.WifiAction
import za.lc79.dash.wifi.WifiConfig
import za.lc79.dash.wifi.WifiConfigStore
import za.lc79.dash.wifi.WifiNet
import za.lc79.dash.wifi.chooseNetwork
import za.lc79.dash.wifi.networkOrder

class WifiTest {
    private fun ReconnectPolicy.step(now: Long, visible: Boolean? = null, connected: Boolean = false, enabled: Boolean = true,
                                     configured: Boolean = true, auto: Boolean = true) =
        decide(now, configured, auto, enabled, connected, visible)

    @Test fun doesNothingUntilConfiguredAndWhenAutoConnectIsOff() {
        val p = ReconnectPolicy()
        assertTrue(p.step(0, configured = false).isEmpty())
        assertTrue(p.step(0, auto = false).isEmpty())
    }

    @Test fun doesNothingWhileConnected() {
        val p = ReconnectPolicy()
        assertTrue(p.step(0, connected = true).isEmpty())
        assertTrue(p.step(60_000, connected = true).isEmpty())
    }

    @Test fun turnsWifiOnAtMostEveryTenSeconds() {
        val p = ReconnectPolicy()
        assertEquals(listOf(WifiAction.ENABLE_WIFI), p.step(0, enabled = false))
        assertTrue(p.step(5_000, enabled = false).isEmpty())
        assertEquals(listOf(WifiAction.ENABLE_WIFI), p.step(10_000, enabled = false))
    }

    @Test fun scansEveryThirtySecondsAndConnectsQuicklyWhenHotspotIsVisible() {
        val p = ReconnectPolicy()
        assertEquals(listOf(WifiAction.SCAN, WifiAction.CONNECT), p.step(0, visible = true))
        assertTrue(p.step(10_000, visible = true).isEmpty())                       // too soon
        assertEquals(listOf(WifiAction.CONNECT), p.step(15_000, visible = true))   // every 15 s while visible
        assertEquals(listOf(WifiAction.SCAN, WifiAction.CONNECT), p.step(30_000, visible = true))
    }

    @Test fun backsOffToOnceAMinuteWhenTheHotspotStaysHidden() {
        val p = ReconnectPolicy()
        var connects = 0
        var t = 0L
        val times = ArrayList<Long>()
        while (t <= 300_000) {
            if (WifiAction.CONNECT in p.step(t, visible = false)) { connects++; times += t }
            t += 2_000
        }
        // three quick tries (every 20 s) then once a minute
        assertEquals(listOf(0L, 20_000L, 40_000L), times.take(3))
        assertTrue(times[3] - times[2] >= 60_000)
        assertTrue("should not hammer a hidden hotspot, got $connects connects in 5 min", connects <= 8)
    }

    @Test fun retriesImmediatelyAfterAConnectionIsLost() {
        val p = ReconnectPolicy()
        p.step(0, visible = false); p.step(20_000, visible = false); p.step(40_000, visible = false)   // backed off
        p.step(100_000, connected = true)                                                               // connected: counters reset
        val first = p.step(200_000, visible = true)
        assertTrue(WifiAction.CONNECT in first)
    }

    private class Mem : KeyValues {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }

    @Test fun settingsPersistAndDefaultsAreSensible() {
        val kv = Mem()
        val a = WifiConfigStore(kv)
        assertEquals(WifiConfig(), a.config.value)
        assertTrue(a.config.value.autoConnect); assertTrue(a.config.value.keepAwake); assertFalse(a.config.value.showAtBoot)
        a.update(WifiConfig(networks = listOf(WifiNet("  Bok's iPhone ", "secret 12+3%"), WifiNet("", "x"), WifiNet("Home Net", "pw")), autoConnect = false, showAtBoot = true))
        val b = WifiConfigStore(kv)                                     // a fresh process, as at boot
        assertEquals(listOf(WifiNet("Bok's iPhone", "secret 12+3%"), WifiNet("Home Net", "pw")), b.config.value.networks)   // trimmed, blank dropped, order kept
        assertFalse(b.config.value.autoConnect)
        assertTrue(b.config.value.showAtBoot)
    }

    @Test fun theSingleHotspotOfOlderVersionsIsKept() {
        val kv = Mem(); kv.put("ssid", "Old iPhone"); kv.put("pass", "p w")
        assertEquals(listOf(WifiNet("Old iPhone", "p w")), WifiConfigStore(kv).config.value.networks)
        val s = WifiConfigStore(kv); s.update(s.config.value.copy(networks = emptyList()))
        assertTrue("a removed network does not come back", WifiConfigStore(kv).config.value.networks.isEmpty())
    }

    @Test fun picksTheHighestPriorityNetworkInRange() {
        val nets = listOf("A", "B", "C").map { WifiNet(it, "p") }
        assertEquals("B", chooseNetwork(nets, setOf("C", "B"), emptySet(), 0)?.ssid)
        assertEquals("C", chooseNetwork(nets, setOf("C", "B"), setOf("B"), 0)?.ssid)                    // B keeps refusing
        assertEquals("B", chooseNetwork(nets, setOf("B"), setOf("B"), 0)?.ssid)                          // nothing better: keep trying it
        assertEquals(listOf("A", "B", "C", "A"), (0..3).map { chooseNetwork(nets, emptySet(), emptySet(), it)?.ssid })   // all hidden: take turns
        assertEquals(null, chooseNetwork(emptyList(), setOf("X"), emptySet(), 3))
        assertEquals(listOf("C", "A", "B"), networkOrder(nets, "C").map { it.ssid })                     // the connected phone's own hotspot first
        assertEquals(listOf("A", "B", "C"), networkOrder(nets, null).map { it.ssid })
    }

    @Test fun eventLogKeepsTheStartAndDropsTheOldMiddle() {
        val log = EventLog(capacity = 5, headSize = 3, clock = { 0L })
        for (i in 1..20) log.add("line $i")
        val l = log.lines()
        assertTrue(l[0].endsWith("line 1") && l[2].endsWith("line 3"))
        assertTrue(l.any { it.contains("older lines dropped") })
        assertTrue(l.last().endsWith("line 20"))
        assertEquals(3 + 1 + 5, l.size)
    }

    @Test fun pickerListIsUniqueStrongestFirstAndKeepsTheConnectedNetwork() {
        val raw = listOf(
            za.lc79.dash.wifi.RawScan("Bok iPhone", -71, 2437), za.lc79.dash.wifi.RawScan("Bok iPhone", -48, 2462),   // two APs: keep -48
            za.lc79.dash.wifi.RawScan("HomeNet", -60, 5200), za.lc79.dash.wifi.RawScan("", -50, 2412),                 // hidden: dropped
            za.lc79.dash.wifi.RawScan(null, -40, 2412), za.lc79.dash.wifi.RawScan("<unknown ssid>", -30, 2412),
            za.lc79.dash.wifi.RawScan("Neighbour", -85, 2412),
        )
        val l = za.lc79.dash.wifi.nearbyFrom(raw, connectedSsid = "CarHotspot", connectedRssi = -55, connectedFreq = 2437)
        assertEquals(listOf("Bok iPhone", "CarHotspot", "HomeNet", "Neighbour"), l.map { it.ssid })
        assertEquals(-48, l[0].rssi)
        assertEquals(2462, l[0].freqMhz)
        // connected network that the scan missed is still offered; one that the scan saw is not duplicated
        assertEquals(1, za.lc79.dash.wifi.nearbyFrom(raw, connectedSsid = "HomeNet").count { it.ssid == "HomeNet" })
        assertTrue(za.lc79.dash.wifi.nearbyFrom(emptyList()).isEmpty())
    }

    @Test fun socketPermissionErrorsAreNotTreatedAsWifiFaults() {
        assertTrue(za.lc79.dash.wifi.isNetworkPermissionError("SocketException: socket failed: EPERM (Operation not permitted)"))
        assertTrue(za.lc79.dash.wifi.isNetworkPermissionError("socket failed: eperm"))
        assertFalse(za.lc79.dash.wifi.isNetworkPermissionError("UnknownHostException: Unable to resolve host"))
        assertFalse(za.lc79.dash.wifi.isNetworkPermissionError("SocketTimeoutException: connect timed out"))
        assertFalse(za.lc79.dash.wifi.isNetworkPermissionError(null))
    }
}
