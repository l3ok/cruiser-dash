package za.lc79.dash

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import za.lc79.dash.data.Elm
import za.lc79.dash.data.EngineAccumulator
import za.lc79.dash.data.Pid

class ObdProtocolTest {
    @Test fun classifiesResponses() {
        assertEquals(Elm.Kind.OK, Elm.classify("41 0C 1A F8 \r\r>"))
        assertEquals(Elm.Kind.NO_DATA, Elm.classify("NO DATA\r\r>"))
        assertEquals(Elm.Kind.UNABLE, Elm.classify("SEARCHING...\r\nUNABLE TO CONNECT\r\r>"))
        assertEquals(Elm.Kind.CAN_ERROR, Elm.classify("CAN ERROR\r\r>"))
        assertEquals(Elm.Kind.UNKNOWN, Elm.classify("?\r\r>"))
        assertEquals(Elm.Kind.TIMEOUT, Elm.classify("41 0C 1A"))
        assertEquals(Elm.Kind.OK, Elm.classify("OK\r\r>"))
    }

    @Test fun parsesPidDataWithAndWithoutSpaces() {
        assertArrayEquals(byteArrayOf(0x1A, 0xF8.toByte()), Elm.pidData("41 0C 1A F8 \r\r>", 0x0C))
        assertArrayEquals(byteArrayOf(0x1A, 0xF8.toByte()), Elm.pidData("410C1AF8\r\r>", 0x0C))
    }

    @Test fun picksTheFirstEcuLineThatMatches() {
        val raw = "SEARCHING...\r41 05 7B\r41 05 7C\r\r>"
        assertArrayEquals(byteArrayOf(0x7B), Elm.pidData(raw, 0x05))
        assertNull(Elm.pidData("41 0D 3C\r\r>", 0x0C))
        assertNull(Elm.pidData("NO DATA\r\r>", 0x0C))
    }

    @Test fun decodesSupportedBitmap() {
        val s = Elm.supported(0x00, byteArrayOf(0x98.toByte(), 0x3A, 0x80.toByte(), 0x13))
        assertEquals(setOf(0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x11, 0x1C, 0x1F, 0x20), s)
        assertEquals(setOf(0x21, 0x40), Elm.supported(0x20, byteArrayOf(0x80.toByte(), 0x00, 0x00, 0x01)))
    }

    @Test fun formulas() {
        assertEquals(1726.0, Elm.decode(Pid.RPM, byteArrayOf(0x1A, 0xF8.toByte()))!!, 0.01)
        assertEquals(83.0, Elm.decode(Pid.COOLANT, byteArrayOf(0x7B))!!, 0.01)
        assertEquals(50.2, Elm.decode(Pid.LOAD, byteArrayOf(0x80.toByte()))!!, 0.1)
        assertEquals(60.0, Elm.decode(Pid.SPEED, byteArrayOf(0x3C))!!, 0.01)
        assertEquals(51.2, Elm.decode(Pid.RAIL, byteArrayOf(0x14, 0x00))!!, 0.01)      // 5120 * 10 kPa = 51.2 MPa
        assertEquals(13.876, Elm.decode(Pid.VOLTS, byteArrayOf(0x36, 0x34))!!, 0.001)
        assertEquals(12.5, Elm.decode(Pid.FUEL_RATE, byteArrayOf(0x00, 0xFA.toByte()))!!, 0.01)
        assertNull(Elm.decode(Pid.RPM, byteArrayOf(0x1A)))
    }

    @Test fun boostIsMapMinusBaroAndValuesExpire() {
        val acc = EngineAccumulator()
        acc.put(Pid.MAP, 150.0, 0, 3_000)
        acc.put(Pid.BARO, 90.0, 0, 3_000)           // Johannesburg-ish altitude
        acc.put(Pid.RPM, 2000.0, 0, 3_000)
        val s = acc.snapshot(1_000)
        assertEquals(60, s.boostKpa)
        assertEquals(2000, s.rpm)
        val later = acc.snapshot(10_000)             // everything stale
        assertNull(later.rpm); assertNull(later.boostKpa)
    }

    @Test fun gearIsMatchedDebouncedAndHeld() {
        val acc = EngineAccumulator(gearRatios = listOf(100.0, 50.0, 30.0))
        fun put(rpm: Double, speed: Double, t: Long) { acc.put(Pid.RPM, rpm, t, 60_000); acc.put(Pid.SPEED, speed, t, 60_000) }
        put(2000.0, 40.0, 0)                                   // ratio 50 -> gear 2 (first match shows at once)
        assertEquals(2, acc.snapshot(0).gear)
        put(2400.0, 40.0, 1_000)                               // ratio 60: matches no gear, but we hold gear 2
        assertEquals(2, acc.snapshot(1_000).gear)
        put(2500.0, 80.0, 2_000)                               // ratio 31.25 -> gear 3 candidate, not yet persistent
        assertEquals(2, acc.snapshot(2_000).gear)
        put(2500.0, 80.0, 3_000)                               // still 3 after >0.8 s -> switch
        assertEquals(3, acc.snapshot(3_000).gear)
        put(2900.0, 40.0, 4_000)                               // ratio 72: no match; held
        assertEquals(3, acc.snapshot(4_000).gear)
        assertNull(acc.snapshot(14_500).gear)                  // 10 s hold expired
    }

    @Test fun gearToleratesRpmRunningAheadOfSpeedAndClearsWhenStopped() {
        val acc = EngineAccumulator(gearRatios = listOf(123.2, 64.9, 38.6, 27.7, 23.2))
        acc.put(Pid.RPM, 41.7 * 50, 0, 60_000); acc.put(Pid.SPEED, 50.0, 0, 60_000)   // 3rd accelerating: ratio 41.7 = +8%
        assertEquals(3, acc.snapshot(0).gear)
        acc.put(Pid.RPM, 800.0, 100, 60_000); acc.put(Pid.SPEED, 0.0, 100, 60_000)     // stopped
        assertNull(acc.snapshot(100).gear)
        acc.put(Pid.RPM, 23.2 * 80, 200, 60_000); acc.put(Pid.SPEED, 80.0, 200, 60_000)
        assertEquals(5, acc.snapshot(200).gear)                                         // 5th is not confused with 4th
    }

    @Test fun fuelRangeNeedsLevelAndRate() {
        val acc = EngineAccumulator(tankLitres = 100.0)
        acc.put(Pid.FUEL_LEVEL, 50.0, 0, 90_000)                                  // ~50%
        assertNull(acc.snapshot(0).rangeKm)                                        // no rate -> no range
        var t = 0L
        repeat(3_600) {                                                            // 1 hour at 100 km/h, 10 L/h
            acc.put(Pid.FUEL_LEVEL, 50.0, t, 90_000)
            acc.put(Pid.FUEL_RATE, 10.0, t, 90_000); acc.put(Pid.SPEED, 100.0, t, 90_000)
            acc.snapshot(t); t += 1_000
        }
        val s = acc.snapshot(t)
        assertEquals(10.0f, s.avgL100!!, 0.3f)
        assertEquals(10.0f, s.instL100!!, 0.01f)
        assertEquals(500.0, s.rangeKm!!.toDouble(), 25.0)
    }

    @Test fun assemblesPositiveRepliesIncludingMultiFrame() {
        assertEquals("0A3B", Elm.positive("61 05 0A 3B \r\r>", "6105"))
        assertEquals("112233445566", Elm.positive("00B\r0: 62 01 00 11 22 33\r1: 44 55 66\r\r>", "620100"))
        assertNull(Elm.positive("NO DATA\r\r>", "6105"))
        assertNull(Elm.positive("7F 21 12\r\r>", "6121"))
        assertEquals("31", Elm.negative("7F 21 31\r\r>"))
    }
}
