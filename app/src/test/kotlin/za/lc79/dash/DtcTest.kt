package za.lc79.dash

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.data.Dtcs
import za.lc79.dash.data.ElmTransport
import za.lc79.dash.data.EngineAccumulator
import za.lc79.dash.data.ObdLog
import za.lc79.dash.data.ObdSession
import za.lc79.dash.data.Pid

class DtcParseTest {
    @Test fun decodesCodes() {
        assertEquals("P0133", Dtcs.code(0x01, 0x33))
        assertEquals("P0420", Dtcs.code(0x04, 0x20))
        assertEquals("P2002", Dtcs.code(0x20, 0x02))
        assertEquals("C0300", Dtcs.code(0x43, 0x00))
        assertEquals("B1234", Dtcs.code(0x92, 0x34))
        assertEquals("U0100", Dtcs.code(0xC1, 0x00))
    }

    @Test fun canRepliesStartWithACountAndAreZeroPadded() {
        assertEquals(listOf("P0133", "P0420"), Dtcs.parse("43 02 01 33 04 20 00 00 \r\r>", 0x03, canCount = true))
        assertEquals(emptyList<String>(), Dtcs.parse("43 00 00 00 00 00 00 00 \r\r>", 0x03, canCount = true))
        assertEquals(emptyList<String>(), Dtcs.parse("43 00 \r\r>", 0x03, canCount = true))
    }

    @Test fun olderBusesListPairsWithoutACount() {
        assertEquals(listOf("P0133", "P0420"), Dtcs.parse("43 01 33 04 20 00 00 \r\r>", 0x03, canCount = false))
    }

    @Test fun multiFrameReplyFromTheDongle() {
        val raw = "00A\r0: 43 03 01 33 04\r1: 20 21 02 00 00\r\r>"
        assertEquals(listOf("P0133", "P0420", "P2102"), Dtcs.parse(raw, 0x03, canCount = true))
    }

    @Test fun pendingAndPermanentUseTheirOwnReplyId() {
        assertEquals(listOf("P0087"), Dtcs.parse("47 01 00 87 \r\r>", 0x07, canCount = true))
        assertEquals(listOf("P2002"), Dtcs.parse("4A 01 20 02 \r\r>", 0x0A, canCount = true))
        assertNull(Dtcs.parse("7F 0A 11 \r\r>", 0x0A, canCount = true))     // service not supported
    }

    @Test fun commonCodesHaveNames() {
        assertTrue(Dtcs.describe("P0087").contains("rail pressure"))
        assertTrue(Dtcs.describe("P1234").contains("Manufacturer"))
        assertEquals("", Dtcs.describe("P0999"))
    }

    @Test fun checkEngineStatusComesFromPid01() {
        val acc = EngineAccumulator(clock = { 0L })
        acc.put(Pid.STATUS, 0x82.toDouble(), 0, 10_000)
        val e = acc.snapshot(0)
        assertEquals(true, e.milOn); assertEquals(2, e.dtcCount)
        acc.put(Pid.STATUS, 0x03.toDouble(), 0, 10_000)
        assertEquals(false, acc.snapshot(0).milOn)
    }
}

private class DtcFakeElm(val script: (String) -> String) : ElmTransport {
    val sent = mutableListOf<String>()
    override suspend fun open() {}
    override suspend fun send(cmd: String, timeoutMs: Long): String { sent += cmd; return script(cmd) }
    override fun close() {}
}

@OptIn(ExperimentalCoroutinesApi::class)
class DtcSessionTest {
    private fun car(cmd: String): String = when (cmd) {
        "ATZ" -> "\r\rELM327 v1.5\r\r>"
        "ATI" -> "ELM327 v1.5\r\r>"
        "ATDPN" -> "A6\r\r>"
        "ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP6", "ATSP0" -> "OK\r\r>"
        "0100" -> "41 00 98 3A 80 13 \r\r>"
        "0120" -> "41 20 80 00 00 01 \r\r>"
        "0140" -> "41 40 00 00 00 00 \r\r>"
        "010C1" -> "41 0C 0B B8 \r\r>"
        "010D1" -> "41 0D 00 \r\r>"
        "01011", "0101" -> "41 01 82 07 E1 00 \r\r>"
        "03" -> "43 02 01 33 04 20 00 00 \r\r>"
        "07" -> "NO DATA\r\r>"
        "0A" -> "7F 0A 11 \r\r>"
        "04" -> "44 \r\r>"
        else -> "NO DATA\r\r>"
    }

    @Test fun readsStoredPendingAndPermanentCodes() = runTest {
        val log = ObdLog(); val fake = DtcFakeElm(::car); val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(500)
        manual.trySend("!DTC")
        advanceTimeBy(1_000)
        job.cancel()
        val d = log.dtc.value
        assertEquals(listOf("P0133", "P0420"), d.stored!!.map { it.code })
        assertEquals(emptyList<Any>(), d.pending)
        assertNull(d.permanent)                       // the ECU says "not supported"
        assertEquals(true, d.mil); assertEquals(2, d.count)
    }

    @Test fun clearingSendsServiceO4AndReadsAgain() = runTest {
        val log = ObdLog(); val fake = DtcFakeElm(::car); val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(500)
        manual.trySend("!CLEARDTC")
        advanceTimeBy(1_000)
        job.cancel()
        assertTrue("04" in fake.sent)
        assertTrue(log.dtc.value.message.startsWith("Codes cleared"))
        assertTrue(fake.sent.lastIndexOf("03") > fake.sent.indexOf("04"))     // re-read after the clear
    }

    @Test fun clearingIsAllowedWhileMoving() = runTest {
        val log = ObdLog()
        val fake = DtcFakeElm { c -> if (c == "010D1") "41 0D 50 \r\r>" else car(c) }       // 80 km/h
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(1_500)
        manual.trySend("!CLEARDTC")
        advanceTimeBy(1_000)
        job.cancel()
        assertTrue("04" in fake.sent)
        assertTrue(log.dtc.value.message.startsWith("Codes cleared"))
    }

    @Test fun moduleScanFindsUnitsAndReadsTheirCodesWithoutWritingAnything() = runTest {
        var header = "7DF"
        val log = ObdLog()
        val fake = DtcFakeElm { c ->
            when {
                c.startsWith("ATSH") -> { header = c.removePrefix("ATSH"); "OK\r\r>" }
                c == "3E00" -> if (header == "7B0" || header == "7C0") "7E 00 \r\r>" else "NO DATA\r\r>"
                c == "1902FF" -> when (header) {
                    "7B0" -> "59 02 FF 41 23 01 09 \r\r>"
                    "7C0" -> "7F 19 12 \r\r>"
                    else -> "NO DATA\r\r>"
                }
                else -> car(c)
            }
        }
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(500)
        manual.trySend("!MODULES")
        advanceTimeBy(5_000)
        job.cancel()
        val m = log.modules.value
        assertTrue(m.finished); assertTrue(!m.running)
        assertEquals(listOf(0x7B0, 0x7C0), m.modules.map { it.request })
        assertEquals("C0123-01", m.modules[0].dtcs!!.single().label)
        assertTrue(m.modules[0].dtcs!!.single().active && m.modules[0].dtcs!!.single().confirmed)
        assertEquals(null, m.modules[1].dtcs)                       // answers 7F 19 12: cannot be read this way
        assertTrue(m.modules[1].note.contains("12"))
        // read-only: only TesterPresent, ReadDTCInformation and header changes were sent while scanning
        assertTrue(fake.sent.none { it.startsWith("04") || it.startsWith("14") || it.startsWith("10") || it.startsWith("2E") || it.startsWith("31") })
        assertTrue(fake.sent.last() == "ATSH7DF" || fake.sent.last().startsWith("01"))     // the normal request address is restored
    }

    @Test fun udsReplyDecoding() {
        val l = Dtcs.parseUds("FF" + "41230109" + "0A15F02F")
        assertEquals(2, l.size)
        assertEquals("C0123", l[0].code); assertEquals(0x01, l[0].failureType); assertEquals(0x09, l[0].status)
        assertEquals("P0A15-F0", l[1].label); assertEquals(0x2F, l[1].status)
        assertTrue(l[0].active && l[0].confirmed)
        assertEquals(emptyList<Any>(), Dtcs.parseUds("FF"))
        assertEquals(emptyList<Any>(), Dtcs.parseUds("FF00000000"))     // an all-zero entry is padding, not a code
    }
}
