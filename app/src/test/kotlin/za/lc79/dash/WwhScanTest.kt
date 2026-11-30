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
import za.lc79.dash.data.ObdLog
import za.lc79.dash.data.ObdSession

@OptIn(ExperimentalCoroutinesApi::class)
class WwhScanTest {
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
        else -> if (c.startsWith("AT")) "OK\r\r>" else "NO DATA\r\r>"
    }

    @Test fun f4f5ScanUsesService22AndRecordsHitsAndNegativeCodes() = runTest {
        val log = ObdLog()
        val fake = Elm { c ->
            when (c) {
                "22F40C" -> "62 F4 0C 1A F8 \r\r>"                  // WWH-OBD copy of rpm
                "22F45E" -> "62 F4 5E 00 FA \r\r>"                  // a fuel-rate-like id, if the ECU had it
                "22F500" -> "7F 22 31 \r\r>"                        // requestOutOfRange
                else -> if (c.startsWith("22")) "NO DATA\r\r>" else base(c)
            }
        }
        val manual = Channel<String>(Channel.UNLIMITED)
        val s = ObdSession(fake, log, EngineAccumulator(clock = { testScheduler.currentTime }), { testScheduler.currentTime }, {}, {})
        val job = launch { s.run(manual) }
        advanceTimeBy(500)
        manual.trySend("!SCANF4")
        advanceTimeBy(2_000)
        job.cancel()
        val text = log.exportText()
        assertTrue(text.contains("=== SCAN 22F4 START"))
        assertTrue(text.contains("HIT 22F4 F40C -> 1AF8"))
        assertTrue(text.contains("HIT 22F4 F45E -> 00FA"))
        assertTrue(text.contains("NRCs={31=1}"))
        assertTrue(fake.sent.contains("22F400") && fake.sent.contains("22F5FF"))   // full F400..F5FF sweep
        assertFalse(fake.sent.any { it.startsWith("22F6") })
        assertEquals(512, fake.sent.count { it.startsWith("22F4") || it.startsWith("22F5") })
        assertEquals("ATSH7DF", fake.sent.last { it.startsWith("ATSH") })        // broadcast header restored
    }
}
