package za.lc79.dash

import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import za.lc79.dash.data.EngineState
import za.lc79.dash.ui.History

class HistoryTest {
    /** The crash from the radio: the recorder thread pushes while the screen iterates the graph's samples. */
    @Test fun readingWhileAnotherThreadPushesNeverThrows() {
        val h = History(cap = 240)
        val failure = AtomicReference<Throwable>()
        val writer = Thread {
            try { repeat(60_000) { h.push(EngineState(boostKpa = it % 150), null) } } catch (e: Throwable) { failure.set(e) }
        }
        writer.start()
        var reads = 0
        try {
            while (writer.isAlive) { var sum = 0f; h.boost.forEachIndexed { _, v -> sum += v }; for (v in h.boost) sum += v; reads++ }
        } catch (e: Throwable) { failure.set(e) }
        writer.join()
        assertNull("iterating the history while it is being pushed threw: ${failure.get()}", failure.get())
        assertEquals(240, h.boost.size)
    }

    @Test fun clearEmptiesEverySeries() {
        val h = History()
        h.push(EngineState(boostKpa = 10, coolantC = 80), null)
        h.clear()
        assertEquals(0, h.boost.size + h.coolant.size + h.l100.size + h.amps.size)
    }
}
