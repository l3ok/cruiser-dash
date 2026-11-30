package za.lc79.dash.data

import kotlinx.coroutines.flow.Flow

/**
 * Anything that can feed the dashboard. The UI only knows this interface, so
 * the simulator can later be swapped for the real OBD + Victron BLE sources.
 */
interface DashboardSource {
    val state: Flow<DashboardState>
}
