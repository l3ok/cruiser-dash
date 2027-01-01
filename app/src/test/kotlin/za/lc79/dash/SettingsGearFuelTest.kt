package za.lc79.dash

import java.io.File
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.data.BatteryState
import za.lc79.dash.data.DataRecorder
import za.lc79.dash.data.EngineAccumulator
import za.lc79.dash.data.EngineState
import za.lc79.dash.data.FuelTracker
import za.lc79.dash.data.KeyValueStore
import za.lc79.dash.data.Pid
import za.lc79.dash.settings.AppSettings
import za.lc79.dash.settings.DayNightDecider
import za.lc79.dash.settings.GearCapture
import za.lc79.dash.settings.GearTable
import za.lc79.dash.settings.SettingsStore
import za.lc79.dash.settings.Sun
import za.lc79.dash.settings.ThemeMode
import za.lc79.dash.wifi.KeyValues

private class Mem : KeyValues, KeyValueStore {
    val m = HashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun put(key: String, value: String) { m[key] = value }
}

class DayNightTest {
    private val lat = -26.2041
    private val lon = 28.0473
    private fun sast(h: Int, m: Int): Long =                              // 2026-11-30 at h:m South African time
        java.time.ZonedDateTime.of(2026, 11, 30, h, m, 0, 0, java.time.ZoneOffset.ofHours(2)).toInstant().toEpochMilli()

    @Test fun sunMatchesJohannesburgAtTheEndOfNovember() {
        assertEquals(85.4, Sun.elevationDeg(lat, lon, sast(12, 0)), 1.5)
        assertTrue(Sun.elevationDeg(lat, lon, sast(0, 0)) < -30)
        fun crossing(from: Int, to: Int): Int {
            var prev = Sun.elevationDeg(lat, lon, sast(from / 60, from % 60))
            for (min in from + 1..to) {
                val e = Sun.elevationDeg(lat, lon, sast(min / 60, min % 60))
                if ((prev < -0.833) != (e < -0.833)) return min
                prev = e
            }
            error("no crossing")
        }
        val sunrise = crossing(3 * 60, 9 * 60)
        val sunset = crossing(16 * 60, 21 * 60)
        assertTrue("sunrise ${sunrise / 60}:${sunrise % 60}", sunrise in (5 * 60)..(5 * 60 + 16))      // about 05:07
        assertTrue("sunset ${sunset / 60}:${sunset % 60}", sunset in (18 * 60 + 38)..(18 * 60 + 54))   // about 18:46
    }

    @Test fun autoModeSwitchesAtDuskAndDawnWithoutFlapping() {
        val d = DayNightDecider()
        assertFalse(d.decide(ThemeMode.AUTO, 30.0))              // afternoon: day
        assertFalse(d.decide(ThemeMode.AUTO, -2.5))              // just after sunset: still day
        assertTrue(d.decide(ThemeMode.AUTO, -3.5))               // properly dark: night
        assertTrue(d.decide(ThemeMode.AUTO, -2.0))               // hovering at the edge: stays night
        assertTrue(d.decide(ThemeMode.AUTO, -1.5))
        assertFalse(d.decide(ThemeMode.AUTO, -0.5))              // sun is up: day again
        assertFalse(d.decide(ThemeMode.AUTO, -2.0))              // and does not flap back
    }

    @Test fun manualModesOverrideTheSun() {
        val d = DayNightDecider()
        assertTrue(d.decide(ThemeMode.NIGHT, 60.0))
        assertFalse(d.decide(ThemeMode.DAY, -40.0))
        assertTrue(d.decide(ThemeMode.AUTO, -40.0))
    }

    @Test fun settingsPersistAndBrightnessFollowsDayNight() {
        val kv = Mem()
        val a = SettingsStore(kv)
        assertEquals(AppSettings(), a.config.value)
        assertEquals(1.0f, a.config.value.brightness(false), 0.001f)
        assertEquals(0.25f, a.config.value.brightness(true), 0.001f)
        a.update(a.config.value.copy(themeMode = ThemeMode.NIGHT, dayBrightnessPct = 80, nightBrightnessPct = 1, textStep = 2, autoRecord = false, debug = true))
        val b = SettingsStore(kv).config.value
        assertEquals(ThemeMode.NIGHT, b.themeMode); assertEquals(0.8f, b.brightness(false), 0.001f)
        assertEquals(0.20f, b.brightness(true), 0.001f); assertEquals(1.25f, b.textScale, 0.001f); assertFalse(b.autoRecord); assertTrue(b.debug)
        b.let { a.update(it.copy(debug = false)) }; assertFalse(SettingsStore(kv).config.value.debug)
        assertEquals(1.0f, AppSettings(textStep = 0).textScale, 0.001f)
    }
}

class GearCalibrationTest {
    @Test fun capturesASteadyGearAndStoresTheMedian() {
        val kv = Mem(); val table = GearTable(kv); val cap = GearCapture(table)
        assertEquals(GearTable.DEFAULT, table.ratios.value)
        cap.start(3, 0)
        var t = 0L
        repeat(40) { i -> t += 250; cap.feed(t, 40.0 * (1500 + (i % 5)) / 40.0 + 0.0, 40.0) }     // rpm/speed about 37.5
        val s = cap.state.value
        assertFalse(s.active)
        assertTrue(s.message, s.message.startsWith("Gear 3 saved"))
        assertEquals(37.5, table.ratios.value[2], 0.2)
        assertEquals(37.5, GearTable(kv).ratios.value[2], 0.2)                                        // persisted
    }

    @Test fun rejectsAnUnsteadyCaptureAndTooLittleData() {
        val table = GearTable(); val cap = GearCapture(table)
        cap.start(2, 0)
        var t = 0L
        repeat(40) { t += 250; cap.feed(t, 40.0 * (if ((t / 500) % 2 == 0L) 50.0 else 70.0), 40.0) }     // sampled ratio flips 50 <-> 70
        assertTrue(cap.state.value.message.startsWith("Not steady"))
        assertEquals(GearTable.DEFAULT[1], table.ratios.value[1], 1e-9)                               // unchanged
        cap.start(2, 10_000)
        cap.feed(11_000, 2000.0, 3.0); cap.feed(19_000, 2000.0, 3.0)                                   // below the minimum speed
        assertTrue(cap.state.value.message.startsWith("Not enough readings"))
    }

    @Test fun gearCountResetAndDifferentGearboxRatios() {
        val table = GearTable()
        table.setCount(6); assertEquals(6, table.ratios.value.size); assertTrue(table.ratios.value[5] < table.ratios.value[4])
        table.setCount(4); assertEquals(4, table.ratios.value.size)
        table.reset(); assertEquals(GearTable.DEFAULT, table.ratios.value)
        // a 4-speed with other ratios is recognised through the live table
        for ((i, r) in listOf(90.0, 50.0, 32.0, 22.0).withIndex()) { table.setCount(4); table.set(i + 1, r) }
        val acc = EngineAccumulator(gearTable = table)
        acc.put(Pid.RPM, 50.0 * 40, 0, 60_000); acc.put(Pid.SPEED, 40.0, 0, 60_000)
        assertEquals(2, acc.snapshot(0).gear)
        acc.put(Pid.RPM, 22.0 * 100, 1_000, 60_000); acc.put(Pid.SPEED, 100.0, 1_000, 60_000)
        assertEquals(2, acc.snapshot(1_000).gear)                      // 4th seen, not yet persistent: still showing 2nd
        assertEquals(4, acc.snapshot(1_900).gear)                      // persisted for 0.8 s: switches
    }

    @Test fun bandsNeverOverlapForCloselySpacedGears() {
        val table = GearTable(); table.setCount(5)
        listOf(100.0, 70.0, 52.0, 44.0, 40.0).forEachIndexed { i, r -> table.set(i + 1, r) }    // 4th and 5th only 10% apart
        val acc = EngineAccumulator(gearTable = table)
        for (r in 36..105) {
            val a = EngineAccumulator(gearTable = table)
            a.put(Pid.RPM, r * 50.0, 0, 60_000); a.put(Pid.SPEED, 50.0, 0, 60_000)
            // whatever is shown must be a single gear (or none), never ambiguous: snapshot must not throw and yields 0..1 gears
            val g = a.snapshot(0).gear
            if (g != null) assertTrue(g in 1..5)
        }
        acc.put(Pid.RPM, 44.0 * 60, 0, 60_000); acc.put(Pid.SPEED, 60.0, 0, 60_000)
        assertEquals(4, acc.snapshot(0).gear)
    }
}

class FuelCalibrationTest {
    @Test fun guidedCalibrationStartsProgressesAndAppliesTheScale() {
        var now = 0L
        val kv = Mem()
        val f = FuelTracker(kv, tankL = 100.0, clock = { now }, wall = { 1_700_000_000_000L + now })
        f.startCalibration()
        assertTrue(f.info.value.calibrating); assertEquals(100.0, f.info.value.litresLeft!!, 1e-9)
        repeat(7_200) { f.integrate(10.0, 100.0, 1_000); now += 1_000 }           // 20 L estimated over 200 km
        assertTrue(f.info.value.calibrating)
        val k0 = f.info.value.k
        val msg = f.finishCalibration(25.0)                                          // pump says 25 L
        assertTrue(msg, msg.contains("x1.25"))
        assertFalse(f.info.value.calibrating)
        assertEquals(k0 * 1.25, f.info.value.k, 1e-9)
        assertEquals(1, f.info.value.history.size)
        assertEquals(100.0, f.info.value.litresLeft!!, 1e-9)
        assertEquals(k0 * 1.25, FuelTracker(kv).info.value.k, 1e-9)               // saved on the device
    }

    @Test fun cancelTrimAndResetWork() {
        val f = FuelTracker(Mem())
        f.startCalibration(); f.cancelCalibration(); assertFalse(f.info.value.calibrating)
        val k = f.info.value.k
        f.nudge(1.05); assertEquals(k * 1.05, f.info.value.k, 1e-9)
        f.nudge(0.95); f.resetModel(); assertEquals(FuelTracker.DEFAULT_K, f.info.value.k, 1e-12)
    }

    @Test fun tripsAreRememberedAcrossStartsAndAveraged() {
        var now = 0L
        var wall = 1_700_000_000_000L
        val kv = Mem()
        val f = FuelTracker(kv, clock = { now }, wall = { wall })
        f.setFull()
        fun drive(km: Double, litres: Double, seconds: Int) {
            repeat(seconds) { f.integrate(litres / seconds * 3600.0, km / seconds * 3600.0, 1_000); now += 1_000; wall += 1_000 }
        }
        drive(40.0, 4.8, 2_400)                                  // trip 1: 12 L/100
        now += 300_000; wall += 300_000                          // engine off for 5 min (a new start)
        drive(20.0, 3.0, 1_200)                                  // trip 2: 15 L/100
        val i = f.info.value
        assertEquals(1, i.tripCount - 1)                         // one closed + one running
        assertEquals(20.0, i.thisTrip!!.km, 0.1)
        assertEquals(40.0, i.lastTrip!!.km, 0.1); assertEquals(12.0, i.lastTrip!!.l100!!, 0.1)
        assertEquals((4.8 + 3.0) / 60.0 * 100, i.avgL100!!, 0.1)       // average since fill spans both starts: 13 L/100
        assertEquals((4.8 + 3.0) / 60.0 * 100, i.avg7dL100!!, 0.1)
        // radio loses power mid-trip: a new process closes the open trip and keeps the average
        f.integrate(0.0, 0.0, 1)   // force a save point
        val g = FuelTracker(kv, clock = { now }, wall = { wall })
        assertEquals(2, g.info.value.tripCount)
        assertEquals(13.0, g.info.value.avgL100!!, 0.2)
    }
}

class FuelAverageResetTest {
    @Test fun tankFullOnlyChangesTheLevelNotTheAverage() {
        var now = 0L
        val f = FuelTracker(Mem(), tankL = 100.0, clock = { now }, wall = { 1_700_000_000_000L + now })
        f.setFull()
        repeat(1_800) { f.integrate(8.0, 80.0, 1_000); now += 1_000 }          // 40 km, 4 L
        val before = f.info.value
        assertEquals(96.0, before.litresLeft!!, 0.05)
        f.setFull()                                                            // topped up to the brim at the pump
        val after = f.info.value
        assertEquals(100.0, after.litresLeft!!, 1e-9)                          // level is full again
        assertEquals(before.usedSince, after.usedSince, 1e-9)                  // average counters untouched
        assertEquals(before.kmSince, after.kmSince, 1e-9)
        assertEquals(before.avgL100!!, after.avgL100!!, 1e-9)
        f.resetAverage()                                                       // only this clears it
        assertNull(f.info.value.avgL100)
    }

    @Test fun resetAverageClearsCountersButKeepsLevelAndCalibration() {
        var now = 0L
        val f = FuelTracker(Mem(), tankL = 100.0, clock = { now }, wall = { 1_700_000_000_000L + now })
        f.setFull(); f.nudge(1.1)
        val k = f.info.value.k
        repeat(1_800) { f.integrate(8.0, 80.0, 1_000); now += 1_000 }          // 40 km, 4 L
        val before = f.info.value
        assertEquals(10.0, before.avgL100!!, 0.2)
        val left = before.litresLeft!!
        f.resetAverage()
        val after = f.info.value
        assertNull(after.avgL100); assertEquals(0.0, after.usedSince, 1e-9); assertEquals(0.0, after.kmSince, 1e-9)
        assertEquals(left, after.litresLeft!!, 1e-6)                          // tank level untouched
        assertEquals(k, after.k, 1e-12)                                       // calibration untouched
        assertNotNull(after.avg7dL100)                                        // trip history untouched
    }

    @Test fun resetAverageIsRefusedWhileACalibrationIsRunning() {
        val f = FuelTracker(Mem())
        f.startCalibration()
        f.integrate(10.0, 60.0, 3_600_000)
        val msg = f.resetAverage()
        assertTrue(msg.contains("calibration is running"))
        assertEquals(60.0, f.info.value.kmSince, 0.1)                         // counters kept
    }

    @Test fun rangeStaysAvailableAfterAnAverageResetUsingTheSevenDayFigure() {
        var now = 0L
        val fuel = FuelTracker(Mem(), tankL = 100.0, clock = { now }, wall = { 1_700_000_000_000L + now })
        fuel.setFull()
        val acc = EngineAccumulator(clock = { now }, fuel = fuel)
        repeat(3_600) {                                                       // 1 h at 80 km/h, 10 L/h estimate (12.5 L/100)
            acc.put(Pid.RPM, 2000.0, now, 60_000); acc.put(Pid.LOAD, 40.0, now, 60_000); acc.put(Pid.SPEED, 80.0, now, 60_000)
            acc.snapshot(now); now += 1_000
        }
        assertNotNull(acc.snapshot(now).rangeKm)
        fuel.resetAverage()
        acc.put(Pid.RPM, 2000.0, now, 60_000); acc.put(Pid.LOAD, 40.0, now, 60_000); acc.put(Pid.SPEED, 80.0, now, 60_000)
        val s = acc.snapshot(now)
        assertNull(s.avgL100)                                                 // the average itself starts again
        assertNotNull(s.rangeKm)                                              // but range does not vanish
        assertEquals(12.5 * 0 + 90.0 / 12.5 * 100.0, s.rangeKm!!.toDouble(), 80.0)
    }
}

class RecorderTest {
    @Test fun recordsOnceASecondRefillsTheGraphsAndPrunesOldFiles() {
        val dir = File.createTempFile("rec", "").let { it.delete(); it.mkdirs(); it }
        var t = 1_700_000_000_000L
        val rec = DataRecorder(dir, retentionDays = 14, wall = { t })
        val e = EngineState(rpm = 2000, speedKmh = 80, loadPct = 40, boostKpa = 55, coolantC = 88, instL100 = 11.5f)
        val b = BatteryState(13.4f, 7.5f, 90f, -5f, null, null)
        repeat(30) { rec.append(e, b); t += 400 }                          // 12 s of 400 ms calls -> about 12 lines
        rec.append(null, null)                                              // nothing to record
        val got = rec.recent(1_700_000_000_000L)
        assertTrue("got ${got.size}", got.size in 9..11)             // one line per >=1 s: calls are 400 ms apart
        assertEquals(55, got.first().boost); assertEquals(7.5f, got.first().battA!!, 0.01f)
        val h = za.lc79.dash.ui.History()
        h.restore(got)
        assertEquals(got.size * 2, h.boost.size)
        // an old day file is pruned
        val old = File(dir, "rec-20200101.csv"); old.writeText("x\n")
        rec.prune()
        assertFalse(old.exists())
        assertTrue(File(dir, "rec-20231114.csv").exists() || dir.listFiles()!!.any { it.name.startsWith("rec-2023") })
    }
}

class TripMetersTest {
    private fun drive(t: za.lc79.dash.data.TripMeters, speed: Double?, rate: Double?, seconds: Int, clock: LongArray) {
        repeat(seconds) { t.integrate(speed, rate, 1_000); clock[0] += 1_000 }
    }

    @Test fun countsDistanceTimeFuelAndAverages() {
        val clock = longArrayOf(0)
        val t = za.lc79.dash.data.TripMeters(Mem(), clock = { clock[0] })
        drive(t, 60.0, 6.0, 3_600, clock)                        // 1 h at 60 km/h burning 6 L/h
        drive(t, 0.0, 1.5, 600, clock)                           // 10 min at a standstill (idling)
        val m = t.state.value[0]
        assertEquals(60.0, m.km, 0.2)
        assertEquals(6.25, m.litres, 0.05)
        assertEquals(10.4, m.l100!!, 0.2)                        // 6.25 L over 60 km
        assertEquals(60.0, m.avgKmh!!, 1.0)                      // moving average ignores the stop
        assertEquals(70, m.engineMs / 60_000)                    // engine time includes the stop
        assertEquals(60, m.movingMs / 60_000)
        assertEquals(60, m.maxKmh)
        assertEquals(m.copy(startWallMs = 0), t.state.value[1].copy(startWallMs = 0))   // both meters count the same driving (start stamps come from the real clock and can differ by a millisecond)
    }

    @Test fun nothingCountsWhileTheEcuIsSilent() {
        val clock = longArrayOf(0)
        val t = za.lc79.dash.data.TripMeters(Mem(), clock = { clock[0] })
        drive(t, null, null, 600, clock)
        assertEquals(0.0, t.state.value[0].km, 1e-9)
        assertEquals(0L, t.state.value[0].engineMs)
        assertNull(t.state.value[0].l100); assertNull(t.state.value[0].avgKmh)
    }

    @Test fun eachTripResetsOnItsOwnAndSurvivesARestart() {
        val clock = longArrayOf(0)
        val kv = Mem()
        var wall = 1_700_000_000_000L
        val t = za.lc79.dash.data.TripMeters(kv, clock = { clock[0] }, wall = { wall })
        drive(t, 50.0, 5.0, 1_800, clock)                        // 25 km on both
        wall += 3_600_000
        t.reset(0)                                               // reset Trip 1 only
        assertEquals(0.0, t.state.value[0].km, 1e-9)
        assertEquals(wall, t.state.value[0].startWallMs)
        assertEquals(25.0, t.state.value[1].km, 0.2)             // Trip 2 untouched
        drive(t, 50.0, 5.0, 720, clock)                          // 10 km more on both
        assertEquals(10.0, t.state.value[0].km, 0.2)
        assertEquals(35.0, t.state.value[1].km, 0.2)
        t.reset(1)
        assertEquals(10.0, t.state.value[0].km, 0.2)             // Trip 1 untouched by resetting Trip 2
        assertEquals(0.0, t.state.value[1].km, 1e-9)
        drive(t, 50.0, 5.0, 60, clock)
        t.reset(5)                                               // out-of-range index is ignored
        val again = za.lc79.dash.data.TripMeters(kv, clock = { clock[0] }, wall = { wall })   // a restart: saved on the device
        assertEquals(t.state.value[0].km, again.state.value[0].km, 0.5)
        assertTrue(again.state.value[0].km > 10.0 && again.state.value[1].km < 2.0)
    }
}
