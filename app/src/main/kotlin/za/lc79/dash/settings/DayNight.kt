package za.lc79.dash.settings

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Where the sun is. Low-precision astronomical formulas, good to well under a degree, which is plenty for day/night. */
object Sun {
    fun elevationDeg(latDeg: Double, lonDeg: Double, utcMillis: Long): Double {
        val n = utcMillis / 86_400_000.0 + 2_440_587.5 - 2_451_545.0               // days since J2000.0
        val meanLon = Math.toRadians((280.460 + 0.9856474 * n).mod(360.0))
        val g = Math.toRadians((357.528 + 0.9856003 * n).mod(360.0))
        val lambda = meanLon + Math.toRadians(1.915) * sin(g) + Math.toRadians(0.020) * sin(2 * g)
        val eps = Math.toRadians(23.439 - 0.0000004 * n)
        val dec = asin(sin(eps) * sin(lambda))
        val ra = atan2(cos(eps) * sin(lambda), cos(lambda))
        val gmstHours = (18.697374558 + 24.06570982441908 * n).mod(24.0)
        val lst = Math.toRadians((gmstHours * 15.0 + lonDeg).mod(360.0))
        val ha = lst - ra
        val lat = Math.toRadians(latDeg)
        return Math.toDegrees(asin(sin(lat) * sin(dec) + cos(lat) * cos(dec) * cos(ha)))
    }
}

/**
 * Chooses day or night. AUTO follows the sun with a gap so it does not flap at dusk/dawn: night starts when the sun is
 * 3 degrees below the horizon (dusk is really dark by then) and day returns when it is 1 degree below (dawn is bright).
 */
class DayNightDecider {
    private var night: Boolean? = null

    fun decide(mode: ThemeMode, elevationDeg: Double): Boolean {
        val n = when (mode) {
            ThemeMode.DAY -> false
            ThemeMode.NIGHT -> true
            ThemeMode.AUTO -> {
                val prev = night
                when {
                    prev == null -> elevationDeg < -2.0
                    elevationDeg < -3.0 -> true
                    elevationDeg > -1.0 -> false
                    else -> prev
                }
            }
        }
        night = n
        return n
    }
}
