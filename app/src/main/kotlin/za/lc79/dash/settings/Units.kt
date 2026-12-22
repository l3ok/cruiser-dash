package za.lc79.dash.settings

import java.util.Locale

enum class DistUnit { KM, MI }
enum class TempUnit { C, F }
enum class PressUnit { KPA, BAR, PSI }
enum class EconUnit { L100, KML, MPG }

private const val KM_PER_MI = 1.609344
private const val PSI_PER_KPA = 0.1450377

/** Display units. Everything is measured, stored and calibrated in metric; only what is shown is converted. */
data class Units(
    val dist: DistUnit = DistUnit.KM, val temp: TempUnit = TempUnit.C, val press: PressUnit = PressUnit.KPA, val econ: EconUnit = EconUnit.L100,
) {
    val distUnit get() = if (dist == DistUnit.KM) "km" else "mi"
    val speedUnit get() = if (dist == DistUnit.KM) "km/h" else "mph"
    val tempUnit get() = if (temp == TempUnit.C) "°C" else "°F"
    val pressUnit get() = when (press) { PressUnit.KPA -> "kPa"; PressUnit.BAR -> "bar"; PressUnit.PSI -> "psi" }
    val railUnit get() = when (press) { PressUnit.KPA -> "MPa"; PressUnit.BAR -> "bar"; PressUnit.PSI -> "psi" }
    val econUnit get() = when (econ) { EconUnit.L100 -> "L/100"; EconUnit.KML -> "km/L"; EconUnit.MPG -> "mpg" }

    /** A distance in km, or a speed in km/h. */
    fun dist(km: Number?, decimals: Int = 0) = fmt(km?.toDouble()?.let { if (dist == DistUnit.KM) it else it / KM_PER_MI }, decimals)
    fun temp(c: Number?) = fmt(c?.toDouble()?.let { if (temp == TempUnit.C) it else it * 9 / 5 + 32 }, 0)
    fun boost(kpa: Number?) = when (press) {
        PressUnit.KPA -> fmt(kpa?.toDouble(), 0)
        PressUnit.BAR -> fmt(kpa?.toDouble()?.div(100), 2)
        PressUnit.PSI -> fmt(kpa?.toDouble()?.times(PSI_PER_KPA), 1)
    }
    fun rail(mpa: Number?) = when (press) {
        PressUnit.KPA -> fmt(mpa?.toDouble(), 1)
        PressUnit.BAR -> fmt(mpa?.toDouble()?.times(10), 0)
        PressUnit.PSI -> fmt(mpa?.toDouble()?.times(1000 * PSI_PER_KPA), 0)
    }
    /** Consumption, from litres per 100 km. mpg is per imperial gallon. */
    fun econ(l100: Number?): String {
        val v = l100?.toDouble() ?: return NONE
        return when {
            econ == EconUnit.L100 -> fmt(v, 1)
            v <= 0 -> NONE
            econ == EconUnit.KML -> fmt(100 / v, 1)
            else -> fmt(282.481 / v, 1)
        }
    }

    private fun fmt(v: Double?, d: Int) = v?.let { String.format(Locale.US, "%.${d}f", it) } ?: NONE
    companion object { const val NONE = "--" }
}
