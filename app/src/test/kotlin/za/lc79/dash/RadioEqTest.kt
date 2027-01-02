package za.lc79.dash

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import za.lc79.dash.audio.EqBand
import za.lc79.dash.audio.EqUi
import za.lc79.dash.audio.RadioEq

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class RadioEqTest {
    private class Fake(val opens: Boolean = true, val addOn: Int = 0) : RadioEq.Link {
        val sent = mutableListOf<List<Int>>()
        var send: (Int, Int, Any?) -> Unit = { _, _, _ -> }
        override fun open(onMessage: (Int, Int, Any?) -> Unit): Boolean { send = onMessage; return opens }
        override fun write(a: Int) = addOn
        override fun write(a: Int, b: Int) { sent += listOf(a, b) }
        override fun write(a: Int, b: Int, c: Int) { sent += listOf(a, b, c) }
        override fun write(a: Int, b: Int, c: Int, d: ByteArray): Int? { sent += listOf(a, b, c, d.size); return 0 }
    }
    private val ts18 = "TS18.2.2_20230816.194047_WINDOW-THEME1"
    private var t = 0L
    private fun settings(mode: Int = 1) = byteArrayOf(mode.toByte(), 9, 7, 5, 0, 2, 9, 12, 1, 2, 3, 4, 2, 3, 1, 0)
    private fun eq(l: Fake) = RadioEq(l, { ts18 }, { t })
    private fun ready(l: Fake, mode: Int = 1) = eq(l).apply { refresh(); l.send(266, 0, "a-b-c-xyz1-e"); l.send(257, 0, settings(mode)); l.sent.clear() }

    @Test fun readsTheChipFromTheControllerVersion() {
        assertEquals(1, RadioEq.chip("a-b-c-xyz1-e")); assertEquals(12, RadioEq.chip("a-b-c-xyzC")); assertNull(RadioEq.chip("a-b")); assertNull(RadioEq.chip(null))
        for (c in listOf(3, 6, 7)) assertNull(RadioEq.kind(c, ts18))
        assertEquals(RadioEq.Kind.THREE, RadioEq.kind(1, ts18)); assertNull(RadioEq.kind(1, "TS10.2.2")); assertNull(RadioEq.kind(8, ""))
        assertEquals("a real version text", 8, RadioEq.chip("Ts18.1.1-100-300-A41889-230316(GD330)")); assertEquals(RadioEq.Kind.AK7604, RadioEq.kind(8, ts18))
    }

    @Test fun readsTheSettings() {
        val l = Fake(); val e = ready(l)
        assertEquals(EqUi(EqUi.State.READY, 1, listOf(EqBand(9, 1, 2), EqBand(7, 2, 3), EqBand(5, 3, 1)), 2, 4, 9, 12), e.ui.value)
        assertNull(RadioEq.parse(ByteArray(5))); assertNull(RadioEq.parse(null))
    }

    @Test fun anotherChipIsNeverWrittenTo() {
        val l = Fake(); val e = eq(l); e.refresh(); l.send(266, 0, "a-b-c-xyz7-e"); l.send(257, 0, settings())
        assertEquals(EqUi.State.OTHER, e.ui.value.state)
        l.sent.clear(); e.gain(0, 14); e.preset(3); e.flat(); e.fader(1); e.refresh()
        assertTrue(l.sent.isEmpty())
        val add = Fake(addOn = 35); eq(add).let { it.refresh(); assertEquals(EqUi.State.OTHER, it.ui.value.state) }
    }

    @Test fun nothingIsSetBeforeTheChipIsKnown() {
        val l = Fake(); val e = eq(l); e.refresh(); l.send(257, 0, settings()); e.gain(0, 14); e.loud(3)
        assertEquals(listOf(listOf(266, 255)), l.sent); assertEquals(EqUi.State.ASKING, e.ui.value.state)
    }

    @Test fun saysSoWhenTheRadioDoesNotAnswer() {
        val l = Fake(); val e = eq(l); e.refresh(); ShadowLooper.idleMainLooper(4, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(EqUi.State.NO_ANSWER, e.ui.value.state)
        e.refresh(); l.send(266, 0, "a-b-c-xyz1-e"); l.send(257, 0, settings()); assertEquals(EqUi.State.READY, e.ui.value.state)
        assertEquals(EqUi.State.NO_ANSWER, eq(Fake(opens = false)).let { it.refresh(); it.ui.value.state })
    }

    @Test fun changingAPresetContinuesInTheOwnSettings() {
        val l = Fake(); val e = ready(l, mode = 4); e.gain(0, 12)
        assertEquals(listOf(listOf(257, 0, 16), listOf(257, 1, 12), listOf(257, 8, 1), listOf(257, 12, 2), listOf(257, 2, 7), listOf(257, 9, 2), listOf(257, 13, 3),
            listOf(257, 3, 5), listOf(257, 10, 3), listOf(257, 14, 1)), l.sent)
        l.sent.clear(); e.freq(2, 0)
        assertEquals("only that band", listOf(listOf(257, 3, 5), listOf(257, 10, 0), listOf(257, 14, 1)), l.sent)
        l.sent.clear(); e.gain(0, 12); assertTrue("no change, nothing sent", l.sent.isEmpty())
    }

    @Test fun theSecondOwnSettingStaysChosen() {
        val l = Fake(); val e = ready(l, mode = 17); e.flat()
        assertEquals(listOf(257, 0, 17), l.sent.first()); assertEquals(EqUi.FLAT, e.ui.value.bands)
    }

    @Test fun otherSettings() {
        val l = Fake(); val e = ready(l); e.loud(3); e.sub(1); e.fader(0); e.balance(99); e.preset(5); e.preset(12)
        assertEquals(listOf(listOf(257, 5, 3), listOf(257, 11, 1), listOf(257, 6, 0), listOf(257, 7, 18), listOf(257, 0, 5)), l.sent)
    }

    @Test fun anOldAnswerDoesNotUndoAChangeAndTheRadioIsAskedAgain() {
        val l = Fake(); val e = ready(l, mode = 16); t = 1_000; e.gain(1, 10); l.sent.clear()
        t = 1_100; l.send(257, 0, settings(16)); assertEquals(10, e.ui.value.bands[1].gain)
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS); assertEquals(listOf(listOf(257, 255)), l.sent)
        t = 2_000; l.send(257, 0, settings(16)); assertEquals("what the radio reports counts", 7, e.ui.value.bands[1].gain)
    }
}
