# cruiser-dash

On-device Android dashboard for a 2023 Land Cruiser 79 V8 (1VD-FTV, 5-speed manual), built for a 1024x600 head unit.

![Dashboard at night, with the Google Maps turn strip](screenshots/nav-active-1024x600.png)

| Day theme | Navigation: favourites and trip | Arrival pop-up |
|---|---|---|
| ![Day theme](screenshots/day-1024x600.png) | ![Navigation screen](screenshots/places-1024x600.png) | ![Arrival pop-up](screenshots/arrival-1024x600.png) |

*Screenshots are rendered by the unit tests with simulated data (set `SHOT_DIR` to regenerate them).*

- **Engine data** from an ELM327 Bluetooth dongle: rpm, speed, load, boost, coolant, intake, fuel rail, ECU volts, gear detection.
- **2nd battery** from a Victron SmartShunt (Instant Readout over BLE).
- **Fuel use and range**: an estimate (the ECU reports no fuel level or rate), calibrated on the device from fill-ups; trip meters.
- **Navigation**: Google Maps turn-by-turn strip (reads the Maps notification), favourites and trips synced from Google Drive folders, arrival pop-up with "route to next waypoint".
- **Background service** that starts at boot, reconnects Bluetooth / OBD / Victron / Wi-Fi and records data for graphs and averages.
- Day / night theme, on-device gear and fuel calibration, Wi-Fi hotspot auto-connect and debug log.

## Build
Needs JDK 17 and the Android SDK 34 (set `sdk.dir` in `local.properties`).

    ./gradlew testDebugUnitTest assembleRelease

The release build is minified and debug-signed (sideloaded on the radio). Tests include Robolectric screenshots; set `SHOT_DIR` to write PNGs.

## Secrets
The Victron MAC address and encryption key are not in the repository. Copy `victron.properties.example` to `victron.properties` (git-ignored) and fill it in; they are baked into `BuildConfig` at build time. Without it the app builds but cannot decode the shunt.

## Layout
`app/src/main/kotlin/za/lc79/dash`: `data/` (OBD, Victron, fuel, trips, recorder), `nav/` (Maps listener, Drive sync, planner), `settings/`, `wifi/`, `ui/` (Compose screens). `AppGraph` owns every long-running source; `DashService` keeps it alive.
