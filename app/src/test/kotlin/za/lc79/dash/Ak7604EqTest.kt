package za.lc79.dash

import android.app.Application
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import za.lc79.dash.audio.Ak7604
import za.lc79.dash.audio.EqUi
import za.lc79.dash.audio.Knob
import za.lc79.dash.audio.RadioEq
import za.lc79.dash.wifi.KeyValues

/** The 16-band chip. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class Ak7604EqTest {
    private class Fake(val bands: Int? = 0) : RadioEq.Link {
        val sent = mutableListOf<List<Int>>()
        var send: (Int, Int, Any?) -> Unit = { _, _, _ -> }
        override fun open(onMessage: (Int, Int, Any?) -> Unit): Boolean { send = onMessage; return true }
        override fun write(a: Int) = 0
        override fun write(a: Int, b: Int) { sent += listOf(a, b) }
        override fun write(a: Int, b: Int, c: Int) { sent += listOf(a, b, c) }
        override fun write(a: Int, b: Int, c: Int, d: ByteArray): Int? { sent += listOf(a, b, c, d.size); return bands }
    }
    private class Kv : KeyValues { val m = HashMap<String, String>(); override fun get(key: String) = m[key]; override fun put(key: String, value: String) { m[key] = value } }
    private var t = 0L
    private val kv = Kv()
    private val log = mutableListOf<String>()
    /** Rock, everything as on the photographed radio: bass boost 75 at 160 Hz, subwoofer 0 at 25 Hz, all speakers 9. */
    private fun answer(mode: Int = 10) = ByteArray(64).also { it[0] = mode.toByte(); it[39] = 75; it[40] = 6; for (i in 44..48) it[i] = 9 }
    private fun ready(l: Fake, mode: Int = 10) = RadioEq(l, { "TS18.2.2_20230816" }, { t }, kv) { log += it }.apply {
        refresh(); l.send(266, 0, "Ts18.1.1-100-300-A41889-230316(GD330)"); l.send(257, 0, answer(mode)); l.sent.clear()
    }
    private fun pass(ms: Long) { ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS); t += ms }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun all(db: List<Int>) = (1..16).flatMap { listOf(listOf(257, it, 120 + 10 * db[it - 1], 30), listOf(257, it + 16, 22)) }

    /** Expected values were made with the formula of the radio's own screen. */
    @Test fun filterValuesEqualTheFactoryOnes() {
        assertEquals("3fc20008442b802a002eb6e5c029002d83f67fd50051491b4014004a37de", hex(Ak7604.filter(2, 6)))
        assertEquals("2c8ec7bb7743df13fe4488bd345d3b000000000000000000000000000000", hex(Ak7604.filter(13, -12)))
        assertEquals("3bf51f855346c40ae17aacba400000000000000000000000000000000000", hex(Ak7604.filter(9, 0)))
        val d = java.security.MessageDigest.getInstance("SHA-256")
        for (b in 1..16) for (v in -12..12) d.update(Ak7604.filter(b, v))
        assertEquals("661ecdfd28a18cec119462d341ce274e094338677072b607116a0da575a9a4be", hex(d.digest()))
    }

    @Test fun readsTheSettings() {
        val u = ready(Fake()).ui.value; val w = u.wide!!
        assertEquals(EqUi.State.READY, u.state); assertEquals("Rock", EqUi.PRESETS[u.mode - 1]); assertEquals(Ak7604.PRESETS[4], w.db)
        assertEquals(listOf(7, 6, 0, 0), listOf(Knob.BASS, Knob.BASS_HZ, Knob.SUB, Knob.SUB_HZ).map { w[it] }); assertEquals("160", Ak7604.BASS_HZ[w[Knob.BASS_HZ]])
        assertEquals(9 to 9, u.balance to u.fader)
        assertNull(Ak7604.parse(ByteArray(30), Ak7604.FLAT)); assertTrue(log.any { it.startsWith("equaliser: radio reports 0a 00") })
        for (p in Ak7604.PRESETS) assertEquals(16, p.size)
    }

    @Test fun changingAPresetWaitsThenSendsEveryBand() {
        val l = Fake(); val e = ready(l); e.gain(8, 24)
        assertEquals(listOf(listOf(257, 0, 1)), l.sent); assertTrue(e.ui.value.custom)
        e.gain(0, 0); assertEquals("the second change waits too", 1, l.sent.size)
        l.sent.clear(); pass(600)
        val want = Ak7604.PRESETS[4].toMutableList().also { it[8] = 12; it[0] = -12 }
        assertEquals(all(want), l.sent); assertEquals(want, e.ui.value.wide!!.db)
        l.sent.clear(); pass(100); e.gain(3, 13)
        assertEquals("then only that band", listOf(listOf(257, 4, 130, 30), listOf(257, 20, 22)), l.sent)
        l.sent.clear(); e.gain(3, 13); assertTrue("no change, nothing sent", l.sent.isEmpty())
    }

    @Test fun aPresetChosenAtOnceCancelsTheBands() {
        val l = Fake(); val e = ready(l); e.gain(8, 24); e.preset(2); pass(600)
        assertEquals(listOf(listOf(257, 0, 1), listOf(257, 0, 7)), l.sent.filter { it.size == 3 }); assertEquals(2, l.sent.count { it.size > 2 })
        assertEquals(Ak7604.PRESETS[1], e.ui.value.wide!!.db)
    }

    @Test fun theOwnBandsAreKept() {
        val l = Fake(); val e = ready(l); e.gain(8, 24); pass(600); e.preset(1); pass(1_000); e.preset(16)
        val want = Ak7604.PRESETS[4].toMutableList().also { it[8] = 12 }
        assertEquals(want, e.ui.value.wide!!.db); pass(2_000); l.send(257, 0, answer(1)); assertEquals("after an answer", want, e.ui.value.wide!!.db)
        assertEquals("after a restart", want, ready(Fake(), mode = 1).ui.value.wide!!.db)
    }

    @Test fun afterOpeningAgainEveryBandIsSent() {
        val l = Fake(); val e = ready(l, mode = 1); e.gain(0, 13)
        assertEquals(all(Ak7604.FLAT.toMutableList().also { it[0] = 1 }), l.sent)
    }

    @Test fun flat() { val l = Fake(); ready(l).flat(); pass(600); assertEquals(listOf(listOf(257, 0, 1)) + all(Ak7604.FLAT), l.sent) }

    @Test fun everySettingGoesOutAndComesBackInTheSamePlace() {
        for (k in Knob.entries) {
            val l = Fake(); val e = ready(l); val v = if (k.rest == 0) k.max else 0
            e.turn(mapOf(k to v)); assertEquals(k.name, listOf(listOf(257, k.command, v * k.scale)), l.sent)
            val b = answer().also { it[k.command - 1] = (v * k.scale).toByte() }
            assertEquals(k.name, v, Ak7604.parse(b, Ak7604.FLAT)!!.wide!![k])
        }
        assertEquals("one command each", Knob.entries.size, Knob.entries.map { it.command }.toSet().size)
    }

    @Test fun settingsStayInRangeAndOnlyChangesAreSent() {
        val l = Fake(); val e = ready(l); e.turn(Knob.BASS, 99); e.turn(Knob.BASS, 12); e.preset(5); e.preset(12); e.loud(1); e.sub(1)
        assertEquals("the three-band commands mean something else here", listOf(listOf(257, 40, 120), listOf(257, 0, 10)), l.sent)
    }

    @Test fun balanceAndFaderSetTheSpeakers() {
        val l = Fake(); val e = ready(l); e.fader(0)
        assertEquals("front", listOf(listOf(257, 47, 0), listOf(257, 48, 0)), l.sent); assertEquals(0, e.ui.value.fader)
        e.fader(9); l.sent.clear(); e.balance(18)
        assertEquals("right", listOf(listOf(257, 45, 0), listOf(257, 47, 0)), l.sent)
        e.turn(Knob.VOL_FL, 4); assertNull("one by one", e.ui.value.wide!!.point)
    }

    @Test fun phaseOfOneSpeaker() {
        val w = za.lc79.dash.audio.Wide(knobs = mapOf(Knob.PHASE to 34))
        assertEquals(listOf(false, true, false, false, true), List(5) { w.reversed(it) })
    }

    @Test fun everyListeningPointIsFoundBack() {
        for (b in 0..18) for (f in 0..18) assertEquals(b to f, Ak7604.point(Ak7604.speakers(b, f)))
        assertNull(Ak7604.point(listOf(3, 3, 3, 3)))
    }

    @Test fun saysSoWhenTheBandsCannotBeSent() {
        val l = Fake(bands = null); val e = ready(l); e.gain(0, 24); pass(600)
        assertEquals(EqUi.State.OTHER, e.ui.value.state); assertEquals(2, l.sent.size); assertTrue(log.last().startsWith("!"))
    }
}
