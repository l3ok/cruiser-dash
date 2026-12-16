package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.data.EngineAccumulator
import za.lc79.dash.data.Pid
import za.lc79.dash.settings.GpsFix
import za.lc79.dash.settings.SpeedCal
import za.lc79.dash.settings.SpeedCalMode
import za.lc79.dash.wifi.KeyValues
import kotlin.math.roundToInt

class SpeedCalTest {
    private class Mem : KeyValues {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }

    /** Drives at a true speed: the ECU shows true/ecuError rounded to whole km/h, GPS reports the true speed once a second. */
    private class Sim(val cal: SpeedCal, val ecuError: Double = 1.05) {
        var t = 1_000_000L
        fun drive(
            seconds: Int, kmh: (Int) -> Double = { 90.0 },
            fix: (Long, Double) -> GpsFix = { at, v -> GpsFix(at, (v / 3.6).toFloat(), true, 0.2f, 5f, "gps") },
            gpsAgeMs: Long = 0,
        ) {
            repeat(seconds) { s ->
                val v = kmh(s)
                repeat(5) { cal.noteObd(t, (v / ecuError).roundToInt().toDouble()); t += 200 }
                cal.onGps(t, fix(t - gpsAgeMs, v))
            }
        }
    }

    @Test fun learnsTyreFactorFromSteadyHighwayDriving() {
        val cal = SpeedCal(Mem())
        assertEquals(1.0, cal.factor, 0.0)
        val sim = Sim(cal)
        sim.drive(60)
        assertEquals("not applied before ${SpeedCal.MIN_SAMPLES} samples", 1.0, cal.factor, 0.0)
        sim.drive(240)
        assertTrue("samples=${cal.ui.value.samples}", cal.ui.value.samples >= SpeedCal.MIN_SAMPLES)
        assertEquals(1.05, cal.factor, 0.004)
        assertNotNull(cal.ui.value.autoFactor)
    }

    @Test fun findsTheFactorAcrossDifferentSteadySpeedsDespiteWholeNumberRounding() {
        val cal = SpeedCal()
        val sim = Sim(cal, ecuError = 1.07)
        for (v in listOf(55.0, 72.0, 88.0, 101.0, 113.0, 64.0, 95.0)) sim.drive(45, { v })
        assertEquals(1.07, cal.factor, 0.006)
    }

    private fun accepted(cal: SpeedCal) = cal.ui.value.accepted

    @Test fun rejectsAcceleratingBelowMinimumSpeedStaleNetworkAndPoorFixes() {
        val cal = SpeedCal()
        val sim = Sim(cal)
        sim.drive(60, { 60.0 + it * 2.0 })                                                // accelerating hard
        assertEquals(0, accepted(cal)); assertTrue(cal.ui.value.rejects, cal.ui.value.rejects.contains("not steady"))
        sim.drive(60, { 30.0 })                                                           // below 40 km/h
        assertEquals(0, accepted(cal))
        sim.drive(60, { 90.0 }, fix = { at, v -> GpsFix(at, (v / 3.6).toFloat(), true, 0.2f, 5f, "network") })
        assertEquals(0, accepted(cal)); assertEquals("fix is from 'network', not GPS", cal.ui.value.lastReason)
        sim.drive(60, { 90.0 }, fix = { at, v -> GpsFix(at, (v / 3.6).toFloat(), true, 2.5f, 5f, "gps") })   // speed accuracy 2.5 m/s
        assertEquals(0, accepted(cal)); assertTrue(cal.ui.value.lastReason, cal.ui.value.lastReason.startsWith("GPS speed accuracy poor"))
        sim.drive(60, { 90.0 }, fix = { at, v -> GpsFix(at, (v / 3.6).toFloat(), false, 0.2f, 5f, "gps") })  // no speed in the fix
        assertEquals(0, accepted(cal))
        sim.drive(60, { 90.0 }, gpsAgeMs = 5_000)                                         // fix is 5 s old
        assertEquals(0, accepted(cal)); assertEquals("GPS fix is stale", cal.ui.value.lastReason)
        assertEquals(1.0, cal.factor, 0.0)
        sim.drive(30, { 90.0 })                                                           // and clean driving does count
        assertTrue(accepted(cal) > 0)
    }

    @Test fun fallsBackToPositionAccuracyWhenTheGpsReportsNoSpeedAccuracy() {
        val cal = SpeedCal()
        val sim = Sim(cal)
        sim.drive(30, { 90.0 }, fix = { at, v -> GpsFix(at, (v / 3.6).toFloat(), true, null, 8f, "gps") })
        assertTrue(accepted(cal) > 0)
        val bad = SpeedCal()
        Sim(bad).drive(30, { 90.0 }, fix = { at, v -> GpsFix(at, (v / 3.6).toFloat(), true, null, 60f, "gps") })
        assertEquals(0, accepted(bad)); assertTrue(bad.ui.value.lastReason, bad.ui.value.lastReason.startsWith("GPS position accuracy poor"))
    }

    @Test fun keepsOneSamplePerWindowNotOnePerFix() {
        val cal = SpeedCal()
        Sim(cal).drive(40)
        assertTrue("samples=${cal.ui.value.samples}", cal.ui.value.samples in 5..11)       // 40 s / 4 s windows
    }

    @Test fun persistsAndSurvivesRestartAndResets() {
        val kv = Mem()
        val a = SpeedCal(kv)
        Sim(a).drive(300)
        val f = a.factor
        assertEquals(1.05, f, 0.004)
        val b = SpeedCal(kv)                                                                 // a fresh process
        assertEquals(f, b.factor, 1e-9)
        b.resetLearning()
        assertEquals(1.0, b.factor, 0.0); assertEquals(1.0, SpeedCal(kv).factor, 0.0)
    }

    @Test fun manualAndOffModes() {
        val kv = Mem()
        val c = SpeedCal(kv)
        c.setMode(SpeedCalMode.MANUAL)
        repeat(10) { c.nudgeManual(0.5) }
        assertEquals(1.05, c.factor, 1e-9)
        assertEquals(1.05, SpeedCal(kv).factor, 1e-9)                                        // saved
        Sim(c).drive(60)                                                                     // MANUAL does not learn
        assertEquals(0, c.ui.value.samples)
        c.setMode(SpeedCalMode.OFF); assertEquals(1.0, c.factor, 0.0)
        repeat(200) { c.nudgeManual(5.0) }; c.setMode(SpeedCalMode.MANUAL)
        assertEquals(1.25, c.factor, 1e-9)                                                   // clamped
    }

    @Test fun keepAutoAsManualFreezesTheLearnedValue() {
        val cal = SpeedCal()
        val sim = Sim(cal, 1.04)
        for (v in listOf(55.0, 72.0, 88.0, 101.0, 113.0, 64.0, 95.0)) sim.drive(45, { v })
        cal.freezeAuto()
        assertEquals(SpeedCalMode.MANUAL, cal.ui.value.mode)
        assertEquals(1.04, cal.factor, 0.006)
        assertEquals("frozen value is what AUTO measured", cal.ui.value.manualPct, (cal.factor - 1.0) * 100, 0.06)
    }

    // ---- what the factor changes in the dashboard numbers ---------------------------------------------------------------
    @Test fun factorScalesSpeedDistanceAndConsumptionButNotGearDetection() {
        val kv = Mem()
        val cal = SpeedCal(kv)
        cal.setMode(SpeedCalMode.MANUAL); repeat(10) { cal.nudgeManual(0.5) }                // +5%
        val corrected = EngineAccumulator(gearRatios = listOf(123.2, 64.9, 38.6, 27.7, 23.2), speedCal = cal)
        val plain = EngineAccumulator(gearRatios = listOf(123.2, 64.9, 38.6, 27.7, 23.2))
        var t = 0L
        repeat(3_600) {                                                                       // 1 h at ECU 100 km/h, 10 L/h, 5th gear
            for (a in listOf(corrected, plain)) {
                a.put(Pid.SPEED, 100.0, t, 90_000); a.put(Pid.RPM, 2320.0, t, 90_000); a.put(Pid.FUEL_RATE, 10.0, t, 90_000); a.snapshot(t)
            }
            t += 1_000
        }
        val c = corrected.snapshot(t); val p = plain.snapshot(t)
        assertEquals(105, c.speedKmh); assertEquals(100, p.speedKmh)
        assertEquals(5, c.gear); assertEquals(5, p.gear)                                      // gear still matches raw speed
        assertEquals(10.0f, p.instL100!!, 0.01f)
        assertEquals(10.0f / 1.05f, c.instL100!!, 0.01f)                                      // same litres over more real distance
    }

    @Test fun noCalibrationLeavesEverythingAsBefore() {
        val acc = EngineAccumulator(speedCal = SpeedCal())
        acc.put(Pid.SPEED, 87.0, 0, 60_000)
        assertEquals(87, acc.snapshot(0).speedKmh)
        assertNull(EngineAccumulator(speedCal = SpeedCal()).snapshot(0).speedKmh)
    }
}
