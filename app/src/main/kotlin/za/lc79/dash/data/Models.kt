package za.lc79.dash.data

/**
 * Values from the OBDII dongle. Every field is nullable: the ECU answers some readings and
 * not others, and a field is null again once it has gone stale.
 */
data class EngineState(
    val rpm: Int? = null,
    val speedKmh: Int? = null,
    val gear: Int? = null,           // derived from rpm/speed; null when not a clean match
    val coolantC: Int? = null,
    val intakeC: Int? = null,
    val loadPct: Int? = null,
    val throttlePct: Int? = null,
    val boostKpa: Int? = null,       // MAP minus barometric
    val fuelRailMpa: Float? = null,
    val ecuVolts: Float? = null,
    val mafGps: Float? = null,       // air flow, g/s
    val pedalPct: Int? = null,       // accelerator pedal position
    val milOn: Boolean? = null,      // check-engine light (PID 01)
    val dtcCount: Int? = null,       // stored fault codes (PID 01)
    // Fuel: only present if the ECU supports fuel level (2F) / fuel rate (5E).
    val fuelLitres: Float? = null,
    val fuelLevelPct: Int? = null,
    val fuelRateLph: Float? = null,
    val instL100: Float? = null,
    val avgL100: Float? = null,
    val rangeKm: Int? = null,
)

/** Values from the Victron SmartShunt / BMV (Instant Readout). */
data class BatteryState(
    val voltage: Float,
    val currentA: Float,        // + charging, - discharging (Victron convention)
    val socPct: Float?,         // null until the shunt has synchronised (it reports 'n/a' before that)
    val consumedAh: Float,      // <= 0
    val timeToGoMin: Int?,      // null when not discharging
    val tempC: Int?,            // only if a temp sensor is on the aux input
    val auxVolts: Float? = null, // aux input as voltage (e.g. starter battery)
)

/** State of one data link, shown as a dot in the header. */
enum class LinkState {
    OFF, SCANNING, CONNECTING, LIVE, NO_SIGNAL, WRONG_KEY, LOCATION_OFF, NO_PERMISSION, NOT_PAIRED, ENGINE_OFF, SIM,
}

data class DashboardState(
    val engine: EngineState? = null,
    val battery: BatteryState? = null,
    val engineLink: LinkState = LinkState.OFF,
    val batteryLink: LinkState = LinkState.OFF,
)
