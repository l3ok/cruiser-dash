package za.lc79.dash

import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.data.ElmTransport
import za.lc79.dash.data.EngineAccumulator
import za.lc79.dash.data.EngineState
import za.lc79.dash.data.FuelTracker
import za.lc79.dash.data.KeyValueStore
import za.lc79.dash.data.ObdLog
import za.lc79.dash.data.ObdSession
import za.lc79.dash.data.Pid
import za.lc79.dash.data.TripLogger
import za.lc79.dash.data.TripSink

private class MapStore : KeyValueStore {
    val m = HashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun put(key: String, value: String) { m[key] = value }
}

@OptIn(ExperimentalCoroutinesApi::class)
class FuelTripTest {
    @Test fun estimateIsKTimesRpmTimesLoad() {
        val f = FuelTracker(MapStore())
        assertEquals(0.0125 * 2000 * 0.5, f.estimate(2000.0, 50.0)!!, 1e-9)
        assertNull(f.estimate(null, 50.0))
        assertNull(f.estimate(2000.0, null))
    }

    @Test fun levelCountsDownAndFillUpRecalibrates() {
        var now = 0L
        val f = FuelTracker(MapStore(), tankL = 100.0, clock = { now })
        f.setFull()
        // 2 hours at 10 L/h estimate and 100 km/h -> 20 L estimated, 200 km
        repeat(7_200) { f.integrate(10.0, 100.0, 1_000); now += 1_000 }
        val i = f.info.value
        assertEquals(20.0, i.usedSince, 0.01)
        assertEquals(200.0, i.kmSince, 0.1)
        assertEquals(80.0, i.litresLeft!!, 0.05)
        assertEquals(10.0, i.avgL100!!, 0.01)
        val kBefore = i.k
        // pump says 25 L, estimate said 20 L -> model scaled up by 1.25, tank full again
        val msg = f.fillUp(25.0)
        assertTrue(msg.contains("1.25"))
        assertEquals(kBefore * 1.25, f.info.value.k, 1e-9)
        assertEquals(100.0, f.info.value.litresLeft!!, 1e-9)
        assertEquals(0.0, f.info.value.usedSince, 1e-9)
    }

    @Test fun fillUpWithTooLittleDataDoesNotCalibrate() {
        val f = FuelTracker(MapStore())
        f.setFull()
        val k = f.info.value.k
        f.integrate(10.0, 50.0, 60_000)             // 1 minute only
        assertTrue(f.fillUp(60.0).contains("too little data"))
        assertEquals(k, f.info.value.k, 1e-12)
    }

    @Test fun stateSurvivesRestart() {
        val store = MapStore()
        val f = FuelTracker(store, clock = { 99_999L })
        f.setFull(); f.integrate(12.0, 80.0, 600_000); f.fillUp(1.0)   // saves
        f.setLevel(77.0)
        val g = FuelTracker(store)
        assertEquals(77.0, g.info.value.litresLeft!!, 1e-9)
    }

    @Test fun accumulatorUsesTrackerEstimateWhenEcuReportsNoFuelRate() {
        var now = 0L
        val fuel = FuelTracker(MapStore(), tankL = 100.0, clock = { now })
        fuel.setFull()
        val acc = EngineAccumulator(clock = { now }, fuel = fuel)
        repeat(3_600) {
            acc.put(Pid.RPM, 2000.0, now, 5_000); acc.put(Pid.LOAD, 40.0, now, 5_000); acc.put(Pid.SPEED, 90.0, now, 5_000)
            acc.snapshot(now); now += 1_000
        }
        val s = acc.snapshot(now)
        // 0.0125 * 2000 * 0.4 = 10 L/h for an hour at 90 km/h
        assertEquals(10.0f, s.fuelRateLph!!, 0.01f)
        assertEquals(11.1f, s.instL100!!, 0.1f)
        assertEquals(11.1f, s.avgL100!!, 0.2f)
        assertEquals(90.0, s.fuelLitres!!.toDouble(), 0.2)
        assertEquals(810.0, s.rangeKm!!.toDouble(), 20.0)
    }

    @Test fun tripLoggerWritesCsvAndExportsLatest() {
        val dir = File.createTempFile("trip", "").let { it.delete(); it.mkdirs(); it }
        var t = 1_000L
        val log = TripLogger(dir, clock = { t }, wall = { 1_700_000_000_000L })
        log.row(t, "01-0C", "1AF8", 1726.0)                  // not recording yet: ignored
        log.start("test")
        t += 500; log.row(t, "01-0C", "1AF8", 1726.0)
        t += 500; log.row(t, "21-AD", "000001C1023C4040", null)
        t += 1_000; log.snap(EngineState(rpm = 2000, speedKmh = 80, loadPct = 40, fuelRateLph = 10f), null)
        log.stop()
        val f = log.latestFile()!!
        val lines = f.readLines()
        assertTrue(lines[0].startsWith("# cruiser-dash trip log started"))
        assertEquals("t_ms,id,hex,value,extra", lines[1])
        assertEquals("500,01-0C,1AF8,1726.000,", lines[2])
        assertEquals("1000,21-AD,000001C1023C4040,,", lines[3])
        assertTrue(lines[4].startsWith("2000,SNAP,,10.000,rpm=2000;spd=80;ratio=25.00;"))
        assertFalse(log.status.value.on)
    }

    // ---------- session in trip mode ----------
    private class FakeElm(val script: (String) -> String) : ElmTransport {
        val sent = mutableListOf<String>()
        override suspend fun open() {}
        override suspend fun send(cmd: String, timeoutMs: Long): String { sent += cmd; return script(cmd) }
        override fun close() {}
    }

    private class RecSink : TripSink {
        val ids = mutableListOf<String>()
        val rows = mutableListOf<List<Any?>>()
        override fun row(tMs: Long, id: String, hex: String, value: Double?) { ids += id; rows += listOf(id, hex, value) }
    }

    private fun script(cmd: String): String = when (cmd) {
        "ATZ" -> "ELM327 v1.5\r\r>"
        "ATI" -> "ELM327 v1.5\r\r>"
        "ATDPN" -> "6\r\r>"
        "ATRV" -> "12.4V\r\r>"
        "0100" -> "41 00 98 3B 80 13 \r\r>"
        "0120" -> "41 20 A0 01 A0 01 \r\r>"
        "0140" -> "41 40 42 CE 00 00 \r\r>"
        "010C1" -> "41 0C 1A F8 \r\r>"
        "010B1" -> "41 0B 4D \r\r>"
        "010D1" -> "41 0D 3C \r\r>"
        "01041" -> "41 04 80 \r\r>"
        "01111" -> "41 11 40 \r\r>"
        "01051" -> "41 05 7B \r\r>"
        "010F1" -> "41 0F 4B \r\r>"
        "01101" -> "41 10 0C 80 \r\r>"                 // MAF 32.00 g/s
        "01491" -> "41 49 3F \r\r>"
        "014A1" -> "41 4A 52 \r\r>"
        "01471" -> "41 47 41 \r\r>"
        "21AD" -> "61 AD 00 00 01 C1 02 3C 40 40 \r\r>"
        "21B6" -> "NO DATA\r\r>"
        "21B7" -> "61 B7 06 00 3F 00 00 \r\r>"
        "21DD" -> "61 DD 53 00 4E 4E \r\r>"
        "21DE" -> "NO DATA\r\r>"
        else -> if (cmd.startsWith("ATSH") || cmd.startsWith("ATE") || cmd.startsWith("ATL") || cmd.startsWith("ATS") || cmd.startsWith("ATH") || cmd.startsWith("ATAT") || cmd.startsWith("ATSP")) "OK\r\r>" else "NO DATA\r\r>"
    }

    @Test fun tripModeSwitchesToEngineEcuLogsExtrasAndRestoresHeader() = runTest {
        val fake = FakeElm(::script)
        val sink = RecSink()
        val manual = Channel<String>(Channel.UNLIMITED)
        val acc = EngineAccumulator(clock = { testScheduler.currentTime })
        val s = ObdSession(fake, ObdLog(), acc, { testScheduler.currentTime }, {}, {}, sink)
        val job = launch { s.run(manual) }
        advanceTimeBy(1_000)
        assertTrue(sink.ids.isEmpty())                       // not logging until switched on
        assertFalse(fake.sent.any { it == "01101" })         // extras only polled in trip mode
        manual.trySend("!TRIP1")
        advanceTimeBy(8_000)
        assertTrue("ATSH7E0" in fake.sent)
        assertTrue(sink.ids.contains("01-10"))               // MAF
        assertTrue(sink.ids.contains("01-49"))               // pedal
        assertTrue(sink.ids.contains("21-AD"))               // enhanced candidates
        assertFalse(sink.ids.contains("21-B7"))              // only AD is polled now (the rest were duplicates)
        assertFalse(fake.sent.any { it == "21B6" || it == "21B7" })
        val maf = sink.rows.first { it[0] == "01-10" }
        assertEquals(32.0, maf[2] as Double, 0.001)
        val ad = sink.rows.first { it[0] == "21-AD" }
        assertEquals("000001C1023C4040", ad[1])
        manual.trySend("!TRIP0")
        advanceTimeBy(1_000)
        job.cancel()
        assertEquals("ATSH7DF", fake.sent.last { it.startsWith("ATSH") })
        assertEquals(1, fake.sent.count { it == "ATSH7E0" })
    }

    @Test fun tripModeFallsBackIfEngineEcuRefusesPhysicalAddressing() = runTest {
        val fake = FakeElm { c -> if (c == "ATSH7E0") "?\r\r>" else script(c) }
        val sink = RecSink()
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, ObdLog(), EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {}, sink)
        val job = launch { s.run(manual) }
        advanceTimeBy(500)
        manual.trySend("!TRIP1")
        advanceTimeBy(6_000)
        job.cancel()
        assertTrue(sink.ids.contains("01-10"))               // standard extras still logged
        assertFalse(sink.ids.any { it.startsWith("21-") })   // enhanced ids need 7E0: not attempted
        assertFalse(fake.sent.any { it.startsWith("21") })
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SniffTest {
    private class Elm(val script: (String) -> String) : ElmTransport {
        val sent = mutableListOf<String>()
        override suspend fun open() {}
        override suspend fun send(cmd: String, timeoutMs: Long): String { sent += cmd; return script(cmd) }
        override fun close() {}
    }

    private fun base(c: String): String = when (c) {
        "ATZ", "ATI" -> "ELM327 v1.5\r\r>"
        "ATDPN" -> "6\r\r>"
        "ATRV" -> "12.4V\r\r>"
        "0100" -> "41 00 98 3B 80 13 \r\r>"
        "0120", "0140" -> "41 20 00 00 00 00 \r\r>"
        "010C1" -> "41 0C 1A F8 \r\r>"                       // 1726 rpm
        else -> if (c.startsWith("AT")) "OK\r\r>" else "NO DATA\r\r>"
    }

    @Test fun sniffFindsRpmLikeFieldAndDiffsBetweenRuns() = runTest {
        var word = "1A F8"                                   // 6904 = 1726 x 4
        val log = ObdLog()
        val fake = Elm { c ->
            when (c) {
                "ATMA" -> "2C4 $word 00 00 00 00 00 00\r2C4 $word 00 00 00 00 00 01\r3A0 10 20 30 40 50 60 70 80\r7E8 03 41 0C 1A\rBUFFER FULL\r"
                "" -> "STOPPED\r\r>"
                else -> base(c)
            }
        }
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(1_000)
        manual.trySend("!SNIFF")
        advanceTimeBy(1_000)
        word = "28 00"                                         // different value on the second run
        manual.trySend("!SNIFF")
        advanceTimeBy(1_000)
        job.cancel()
        val text = log.exportText()
        assertTrue(text.contains("=== SNIFF START"))
        assertTrue(text.contains("ID 2C4 n="))
        assertTrue(text.contains("ID 3A0 n="))
        assertTrue(text.contains("RPM-LIKE: ID 2C4 bytes 0-1"))
        assertTrue(text.contains("DIFF ID 2C4 byte 0: 1A-1A (mean 26) -> 28-28 (mean 40)"))
        assertFalse(text.contains("DIFF ID 3A0"))               // unchanged id not reported
        assertTrue(fake.sent.containsAll(listOf("ATH1", "ATCAF0", "ATMA", "ATH0", "ATCAF1")))
        assertEquals("ATCAF1", fake.sent.last { it.startsWith("ATCAF") })   // formatting restored
    }

    @Test fun sniffReportsAGatewayWhenNothingIsHeard() = runTest {
        val log = ObdLog()
        val fake = Elm { c -> when (c) { "ATMA" -> "\r"; "" -> "?\r\r>"; else -> base(c) } }
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(1_000)
        manual.trySend("!SNIFF")
        advanceTimeBy(1_000)
        job.cancel()
        assertTrue(log.exportText().contains("no frames seen"))
        assertEquals("ATCAF1", fake.sent.last { it.startsWith("ATCAF") })
    }
}
