package za.lc79.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import za.lc79.dash.audio.AutoVolume
import za.lc79.dash.audio.AutoVolumeConfig
import za.lc79.dash.phone.batteryPercent

class AutoVolumeTest {
    private val cfg = AutoVolumeConfig(on = true, startKmh = 60, maxKmh = 120, minVol = 10, maxVol = 20)

    /** A radio that obeys at once; time moves half a second per step like the real loop. */
    private inner class Car(var volume: Int, var c: AutoVolumeConfig = cfg) {
        val a = AutoVolume(); var t = 10_000L; var sets = 0; var blocked = false; var biggest = 0
        fun drive(kmh: Int?, seconds: Int = 30): Int {
            repeat(seconds * 2) { t += 500; a.decide(t, c, kmh, volume, blocked)?.let { biggest = maxOf(biggest, Math.abs(it - volume)); volume = it; sets++ } }
            return volume
        }
    }

    @Test fun followsTheSpeedInProportion() {
        val car = Car(10)
        assertEquals(10, car.drive(60)); assertEquals(15, car.drive(90)); assertEquals(20, car.drive(120)); assertEquals(20, car.drive(150)); assertEquals(15, car.drive(90))
        assertEquals("fades one step at a time", 1, car.biggest)
    }

    @Test fun belowTheStartSpeedTheVolumeIsTheDriversAndItScalesUpFromThere() {
        val car = Car(16)
        assertEquals(16, car.drive(40)); assertEquals(0, car.sets)
        assertEquals("scales up from the driver's own volume, not down to a fixed number (16 x1.5)", 24, car.drive(90))
        assertEquals("back to the driver's own volume when slowing down", 16, car.drive(30))
        car.volume = 22
        assertEquals("then left alone", 22, car.drive(30))
    }

    @Test fun aHigherStartingVolumeScalesUpByTheSameRatio() {
        assertEquals("25 x1.5, capped at 30", 30, Car(25).drive(90))
    }

    @Test fun aChangeByHandIsKeptUntilSlowingDown() {
        val car = Car(10); car.drive(90)
        car.volume = 18
        assertEquals(18, car.drive(90)); assertEquals(23, car.drive(120)); assertEquals(18, car.drive(90))
        car.drive(20)
        assertEquals(15, car.drive(90))
    }

    @Test fun smallSpeedChangesDoNotMakeItHunt() {
        val car = Car(10); car.drive(90); val n = car.sets
        repeat(50) { car.drive(88 + it % 5, 2) }
        assertTrue("made ${car.sets - n} changes", car.sets - n <= 1)
    }

    @Test fun staysOffWhenItShould() {
        assertEquals(12, Car(12, cfg.copy(on = false)).drive(120))
        assertEquals("no speed from the car", 12, Car(12).drive(null))
        assertEquals("volume at zero is meant", 0, Car(0).drive(120))
        assertEquals("muted or in a call", 12, Car(12).apply { blocked = true }.drive(120))
        assertNull("volume unknown", AutoVolume().decide(0, cfg, 120, null, false))
    }

    @Test fun waitsForARadioThatAnswersLate() {
        val a = AutoVolume()
        assertEquals(11, a.decide(10_000, cfg, 120, 10, false))
        assertNull(a.decide(10_500, cfg, 120, 10, false))
        assertEquals(12, a.decide(11_000, cfg, 120, 11, false))
    }

    @Test fun settingsCannotCross() {
        assertEquals(AutoVolumeConfig(true, 100, 105, 25, 25), cfg.copy(startKmh = 100, maxKmh = 80, minVol = 25).fixed())
        assertEquals("equal low/high is a flat x1 ratio", 1f, AutoVolumeConfig(true, 100, 105, 20, 20).ratioAt(103), 0f)
        assertEquals(30, cfg.copy(maxVol = 99).fixed().maxVol)
    }

    @Test fun phoneBatterySteps() {
        assertEquals(listOf(0, 60, 100, 87, null, null), listOf(0, 3, 5, 87, -1, 200).map(::batteryPercent))
    }
}
