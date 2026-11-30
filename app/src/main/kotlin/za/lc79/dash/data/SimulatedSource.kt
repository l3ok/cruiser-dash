package za.lc79.dash.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Fake "drive cycle" so the UI can be built and judged without the vehicle.
 * Numbers are loosely modelled on a 1VD-FTV 4.5 V8 diesel 79 Series with a
 * 5-speed manual, plus a 100Ah house battery with a DC-DC charger and fridge.
 */
class SimulatedSource(
    private val stepMs: Long = 100,
    /** Battery integrates faster than real time so SoC visibly moves. */
    private val batteryTimeScale: Double = 30.0,
) : DashboardSource {

    private var t = 0.0
    private var prevSpeed = 0.0
    private var soc = 78.0
    private val tankL = 130.0
    private var litres = 101.0
    private var tripKm = 60.0
    private var tripL = 7.4

    override val state: Flow<DashboardState> = flow {
        while (true) {
            emit(step(stepMs / 1000.0))
            delay(stepMs)
        }
    }

    internal fun step(dt: Double): DashboardState {
        t += dt

        // ---- Vehicle: 0..100 km/h loop every 2 minutes, with a stop at the start
        val speed = max(0.0, 52.0 + 52.0 * sin(2 * PI * t / 120.0 - PI / 2)).coerceAtMost(105.0)
        val accel = (speed - prevSpeed) / dt / 3.6          // m/s^2
        prevSpeed = speed

        // rpm per km/h for gears 1..5
        val ratios = doubleArrayOf(105.0, 58.0, 36.0, 25.0, 19.0)
        var gear = ratios.indexOfFirst { speed * it < 2600.0 }.let { if (it < 0) 4 else it }
        if (speed < 3.0) gear = -1                             // neutral / stopped
        val rpm = if (gear < 0) 750.0 + 20 * sin(t * 3) else max(850.0, speed * ratios[gear])

        val load = (16.0 + speed * 0.28 + accel * 35.0).coerceIn(8.0, 85.0)
        val throttle = (load * 0.85 - 4.0).coerceIn(0.0, 100.0)
        val boost = if (rpm > 1400) (load * 1.25 - 8.0).coerceIn(0.0, 135.0) else 0.0
        val fuelRail = 28.0 + load * 0.55 + rpm / 180.0

        val warm = 1 - exp(-t / 90.0)
        val coolant = 55.0 + 33.0 * warm + load * 0.06 + 1.5 * sin(t / 25.0)
        val intake = 32.0 + load * 0.15 + boost * 0.12

        // ---- Fuel (also sped up so the tank visibly drops)
        val lph = 1.0 + load * 0.2 + (rpm - 750.0).coerceAtLeast(0.0) / 900.0
        val inst = if (speed > 8.0) lph / speed * 100.0 else null
        val scaleF = batteryTimeScale * 0.7
        litres -= lph * dt / 3600.0 * scaleF
        tripL += lph * dt / 3600.0 * scaleF
        tripKm += speed * dt / 3600.0 * scaleF
        if (litres < 6.0) litres = 124.0
        val avg = tripL / tripKm * 100.0

        val engine = EngineState(
            rpm = rpm.toInt(),
            speedKmh = speed.toInt(),
            gear = if (gear < 0) null else gear + 1,
            coolantC = coolant.toInt(),
            intakeC = intake.toInt(),
            loadPct = load.toInt(),
            throttlePct = throttle.toInt(),
            boostKpa = boost.toInt(),
            fuelRailMpa = fuelRail.toFloat(),
            ecuVolts = if (rpm > 800) 13.9f + 0.1f * sin(t.toFloat()) else 12.6f,
            fuelLitres = litres.toFloat(),
            fuelLevelPct = (litres / tankL * 100).toInt(),
            fuelRateLph = lph.toFloat(),
            instL100 = inst?.toFloat(),
            avgL100 = avg.toFloat(),
            rangeKm = (litres / avg * 100.0).toInt(),
        )

        // ---- House battery: fridge cycles, DC-DC charges while driving
        val fridge = if ((t / 25.0).toInt() % 5 < 2) 6.0 else 0.5
        val inverterBurst = if ((t / 17.0).toInt() % 9 == 0) 22.0 else 0.0
        val loadA = 2.5 + fridge + inverterBurst
        val taper = ((100.0 - soc) / 20.0).coerceIn(0.0, 1.0)
        val chargeA = if (speed > 15.0) 28.0 * taper else 0.0
        val netA = chargeA - loadA

        soc = (soc + netA * dt * batteryTimeScale / 3600.0 / 100.0 * 100.0).coerceIn(5.0, 100.0)
        val consumed = -(100.0 - soc)                          // Ah, for a 100Ah bank
        val voltage = 11.9 + soc * 0.0145 + netA * 0.012
        val ttg = if (netA < -0.2) min(99 * 60.0, (soc - 0.0) / 100.0 * 100.0 / -netA * 60.0).toInt() else null

        val battery = BatteryState(
            voltage = voltage.toFloat(),
            currentA = netA.toFloat(),
            socPct = soc.toFloat(),
            consumedAh = consumed.toFloat(),
            timeToGoMin = ttg,
            tempC = (24 + 4 * abs(sin(t / 200.0))).toInt(),
        )

        return DashboardState(engine, battery, LinkState.SIM, LinkState.SIM)
    }
}
