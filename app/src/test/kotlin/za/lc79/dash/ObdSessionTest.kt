package za.lc79.dash

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.data.ElmTransport
import za.lc79.dash.data.EngineAccumulator
import za.lc79.dash.data.EngineState
import za.lc79.dash.data.LinkState
import za.lc79.dash.data.ObdLog
import za.lc79.dash.data.ObdSession

/** A scripted fake ELM327: command -> response. */
private class FakeElm(val script: (String) -> String) : ElmTransport {
    val sent = mutableListOf<String>()
    override suspend fun open() {}
    override suspend fun send(cmd: String, timeoutMs: Long): String { sent += cmd; return script(cmd) }
    override fun close() {}
}

@OptIn(ExperimentalCoroutinesApi::class)
class ObdSessionTest {
    private fun carScript(cmd: String): String = when (cmd) {
        "ATZ" -> "\r\rELM327 v1.5\r\r>"
        "ATI" -> "ELM327 v1.5\r\r>"
        "ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP6", "ATSP0" -> "OK\r\r>"
        "0100" -> "SEARCHING...\r41 00 98 3A 80 13 \r\r>"
        "0120" -> "41 20 80 00 00 01 \r\r>"
        "0140" -> "41 40 00 00 00 00 \r\r>"
        "010C1" -> "41 0C 1A F8 \r\r>"
        "010B1" -> "41 0B 8C \r\r>"
        "010D1" -> "41 0D 3C \r\r>"
        "01041" -> "41 04 80 \r\r>"
        "01111" -> "41 11 40 \r\r>"
        "01051" -> "41 05 7B \r\r>"
        "010F1" -> "41 0F 4B \r\r>"
        else -> "NO DATA\r\r>"
    }

    @Test fun livePollingProducesEngineState() = runTest {
        val links = mutableListOf<LinkState>()
        var engine: EngineState? = null
        val fake = FakeElm(::carScript)
        val acc = EngineAccumulator(clock = { testScheduler.currentTime })
        val s = ObdSession(fake, ObdLog(), acc, { testScheduler.currentTime }, { links += it }, { engine = it })
        val job = launch { s.run(Channel(Channel.UNLIMITED)) }
        advanceTimeBy(2_000)
        job.cancel()

        assertTrue(LinkState.LIVE in links)
        assertEquals(1726, engine!!.rpm)
        assertEquals(60, engine!!.speedKmh)
        assertEquals(83, engine!!.coolantC)
        assertEquals(39, engine!!.boostKpa)                 // MAP 140 - default baro 101
        assertEquals(35, engine!!.intakeC)
        // only supported PIDs are polled: 0x23 (rail) and 0x42 (volts) were not in the bitmap
        assertFalse(fake.sent.any { it.startsWith("0123") || it.startsWith("0142") })
    }

    @Test fun ignitionOffShowsEngineOffNotAnError() = runTest {
        val links = mutableListOf<LinkState>()
        val fake = FakeElm { c -> if (c.startsWith("01")) "UNABLE TO CONNECT\r\r>" else carScript(c) }
        val s = ObdSession(fake, ObdLog(), EngineAccumulator(), { testScheduler.currentTime }, { links += it }, {})
        val job = launch { s.run(Channel(Channel.UNLIMITED)) }
        advanceTimeBy(12_000)
        job.cancel()
        assertTrue(LinkState.ENGINE_OFF in links)
        assertFalse(LinkState.LIVE in links)
        assertTrue(fake.sent.count { it == "0100" } >= 3)    // keeps probing every few seconds
    }

    @Test fun recoversWhenEcuWakesUp() = runTest {
        val links = mutableListOf<LinkState>()
        var awake = false
        val fake = FakeElm { c -> if (!awake && c.startsWith("01")) "UNABLE TO CONNECT\r\r>" else carScript(c) }
        val s = ObdSession(fake, ObdLog(), EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, { links += it }, {})
        val job = launch { s.run(Channel(Channel.UNLIMITED)) }
        advanceTimeBy(6_000); awake = true; advanceTimeBy(8_000)
        job.cancel()
        assertEquals(listOf(LinkState.ENGINE_OFF), links.filter { it == LinkState.ENGINE_OFF }.distinct())
        assertTrue(links.last() == LinkState.LIVE)
    }

    @Test fun dropsResponseCountSuffixIfDongleRejectsIt() = runTest {
        var engine: EngineState? = null
        val fake = FakeElm { c ->
            val suffixed = c.length == 5 && c.startsWith("01") && c.endsWith("1")
            val plainPoll = c.length == 4 && c.startsWith("01") && c !in listOf("0100", "0120", "0140")
            when {
                suffixed -> "?\r\r>"                      // dongle rejects the response-count suffix
                plainPoll -> carScript(c + "1")           // but answers the plain request
                else -> carScript(c)
            }
        }
        val s = ObdSession(fake, ObdLog(), EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, { engine = it })
        val job = launch { s.run(Channel(Channel.UNLIMITED)) }
        advanceTimeBy(3_000)
        job.cancel()
        // After "?" the session retries without the suffix ("010C") and the fake maps that to real data.
        assertTrue(fake.sent.any { it == "010C" })
        assertEquals(1726, engine!!.rpm)
    }

    @Test fun manualCommandsAreSentAndLogged() = runTest {
        val log = ObdLog()
        val fake = FakeElm(::carScript)
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(500)
        manual.trySend("ATDPN")
        advanceTimeBy(500)
        job.cancel()
        assertTrue("ATDPN" in fake.sent)
        assertTrue(log.lines().any { it.contains("> ATDPN") })
    }

    @Test fun scanRecordsHitsAndDiffsAgainstThePreviousScan() = runTest {
        var value = "0A 3B"
        val log = ObdLog()
        val fake = FakeElm { c ->
            when {
                c == "ATSH7E0" || c == "ATSH7DF" -> "OK\r\r>"
                c == "2105" -> "61 05 $value \r\r>"
                c == "2133" -> "61 33 01 \r\r>"
                c.startsWith("21") -> "NO DATA\r\r>"
                else -> carScript(c)
            }
        }
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(500)
        manual.trySend("!SCAN21")
        advanceTimeBy(2_000)
        value = "1F 40"
        manual.trySend("!SCAN21")
        advanceTimeBy(2_000)
        job.cancel()
        val text = log.exportText()
        assertTrue(text.contains("HIT 21 05 -> 0A3B"))
        assertTrue(text.contains("HIT 21 33 -> 01"))
        assertTrue(text.contains("DIFF 21 05: 0A3B -> 1F40"))
        assertFalse(text.contains("DIFF 21 33"))               // unchanged id is not reported
        assertEquals("ATSH7DF", fake.sent.last { it.startsWith("ATSH") })   // header restored
    }

    @Test fun scanAbortsCleanlyIfDongleRefusesHeaderChange() = runTest {
        val log = ObdLog()
        val fake = FakeElm { c -> if (c == "ATSH7E0") "?\r\r>" else carScript(c) }
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(500)
        manual.trySend("!SCAN21")
        advanceTimeBy(1_000)
        job.cancel()
        assertTrue(log.exportText().contains("scan aborted"))
        assertFalse(fake.sent.any { it.startsWith("2105") })
        assertEquals("ATSH7DF", fake.sent.last { it.startsWith("ATSH") })
    }
}
