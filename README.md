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
- **Fault codes:** reads stored, pending and permanent codes with plain-language names, shows a check-engine warning on the dashboard, and clears codes (two taps, only when stopped).
- **Rear camera** button, on TW/Topway radios: opens the radio's own reverse camera screen at any time, with a *Close* button on top (needs *Display over other apps*). Selecting reverse still works as before. Other radios show a settings button there; Settings always opens from the logo.
- **Equaliser** on the media screen, on TW/Topway radios: presets, bass / mid / treble or 16 bands (AK7604), loudness, bass boost, subwoofer, effects, speaker volume, phase and delay, balance and fader, set in the radio's own sound chip so they also cover the FM tuner. On chips it does not know it offers the radio's own equaliser screen.
- Day / night theme, on-device gear and fuel calibration, Wi-Fi hotspot auto-connect.

## Requirements
- An Android head unit or tablet, Android 7+ (built and tested on a UNISOC UIS8581A unit, Android 10 base, 1024x600). It must have Bluetooth, and ideally GPS and Wi-Fi.
- An **ELM327 Bluetooth (classic SPP) OBD-II dongle** in the car. Pair it with the radio first.
- Optional: a **Victron SmartShunt / BMV** with Bluetooth, for the 2nd battery card. Instant Readout must be on, and you need its MAC address and encryption key.
- Optional: **Google Maps** installed and signed in on the radio itself (not Android Auto or CarPlay from a phone), for the turn-by-turn strip and "start navigation".
- Optional: **a Google account on the radio** with **Google Drive** and the folders `cruiser/favs` and `cruiser/trips`, for favourites and trips.
- Optional: a phone hotspot (the app can auto-connect to it) for Maps and Drive syncing in the car.

## Setup guide
1. **Install.** Sideload the APK (USB stick or a download on the radio) and open the app once. Allow the Bluetooth / location permission when asked. Then open the radio's Settings and allow *Display over other apps* for the app if you want it to pop up at boot or when you arrive.
2. **OBD dongle.** Pair the dongle (usually named `OBDII`, PIN 1234 or 0000) in the radio's Bluetooth settings. The app connects to it automatically once Bluetooth is up and the ignition is on.
3. **2nd battery (Victron).** In VictronConnect open the shunt > Settings > Product info > *Instant readout details*, and note the **MAC address** and **encryption key**. In the app tap the logo and fill in the *2nd battery* card, then **Save**. They are kept only on the device, never in the app file or this repository. A wrong key shows "Shunt key mismatch" on the dashboard.
4. **Wi-Fi hotspot (optional).** Tap the Wi-Fi icon, then **Pick** your phone's hotspot and enter its password. On an iPhone, open *Settings > Personal Hotspot* once so the radio can see it.
5. **Google Maps strip (optional).** Install Google Maps on the radio. On the navigation strip tap **Allow** and switch on *Notification access* for "Cruiser Dash navigation". Start a route in Maps; the arrow, distance and ETA appear on the dashboard.
6. **Favourites and trips from Google Drive (optional).**
   1. In Google Drive create the folders `cruiser/favs` and `cruiser/trips`. Each file is a text, CSV or Google Sheet with one place per line: `Name, latitude, longitude` (for example `Home, -26.1234, 28.0567`).
   2. Everything in `cruiser/favs` is merged into one favourites list. In `cruiser/trips` **each file is one trip**: the file name is the trip name and the lines are its stops, in order.
   3. In the app open Settings > *Google Drive*, tap **Sign in**, pick your Google account in Android's account chooser, then accept Google's read-only Drive screen. Change the folder paths here if you use other names, then **Save & sync**.
   4. Open the navigation screen (tap the strip). **Go** starts Google Maps navigation. Pick a trip in the drop-down, then **Next stop**. On arrival a pop-up offers **Route to next**.
   - *If Sign in fails:* Google may refuse Drive access to an app it does not know. Create a free Google Cloud project, enable the Drive API, create an OAuth client of type **Android** with package `za.lc79.dash` and the SHA-1 of the key you signed the APK with (`keytool -list -v -keystore ~/.android/debug.keystore -storepass android`), and add your Google account as a test user.
7. **Calibrate.** Gear calibration (Settings > *Gear calibration*) and fuel calibration (Settings > *Fuel calibration*: fill the tank, Start, drive, refill, Finish with the litres) are done on the device.

## What the car reports (OBD data)
This is what the ECU of the 2023 Land Cruiser 79 V8 (1VD-FTV) reported itself (OBD protocol ISO 15765, 11-bit CAN, via an ELM327 v1.5). Your own vehicle may differ: the OBD log screen (one of the debug tools, see below) shows a "supported PIDs" line after connecting.

**Standard readings (mode 01, "PIDs")**

| PID | Reading | Used by the app |
|---|---|---|
| 0C | Engine speed (rpm) | Dashboard, gear detection |
| 0D | Vehicle speed (km/h) | Dashboard, gear detection, trips |
| 04 | Calculated engine load (%) | Dashboard, fuel estimate |
| 11 | Throttle position (%) | Dashboard |
| 0B | Intake manifold pressure (kPa) | Boost = this minus barometric pressure |
| 33 | Barometric pressure (about 99 kPa) | Boost |
| 05 | Coolant temperature | Dashboard |
| 0F | Intake air temperature | Dashboard |
| 23 | Fuel rail pressure (about 31 MPa at idle) | Dashboard |
| 42 | Control module (ECU) voltage | Dashboard |
| 10 | Air mass flow (g/s) | Trip log |
| 49 / 4A | Accelerator pedal position D / E (%) | Trip log |
| 47 | Throttle position B (%) | Trip log |
| 01 | Monitor status: check-engine light and stored-code count | Check-engine warning, fault codes |
| 1F | Run time since engine start (s) | Not shown yet |
| 30 / 31 | Warm-ups / distance since codes were cleared | Not shown yet |
| 21 / 4D / 4E | Distance and time with the light on / since codes were cleared | Not shown yet |
| 1C | OBD standard (reports EOBD) | Not shown yet |
| 4F | Maximum values of some sensor readings | Not shown yet |
| 00 / 20 / 40 | Lists of which other PIDs exist | Internal |

**Not available on this ECU:** fuel level (2F), fuel flow (5E and 81-9F), gearbox temperature (5-speed manual), and injection quantity (not found anywhere, including the Toyota-specific mode 21 list). That is why fuel use is an estimate calibrated by fill-ups, and why the gear is worked out from rpm and speed.

**Toyota-specific extras (mode 21):** about 54 ids answer (A3, AD, B6-BA, C0-C2, DC-E4, E6, E7, EA, EE, F1, F3 and mirrors of the standard ones). Most repeat the standard readings; AD is a fuel-on flag (0 when coasting on overrun), C1 reads "VD" (the engine family) and C2 a calibration ID. The rest are not decoded. The OBD log screen can sweep them (Scan 21, Scan 22, Scan F4/F5, CAN sniff) and export the results.

**Fault codes (services 03, 07, 0A, 04)**
- Open Settings > **Fault codes** (or tap the OBD icon, or the red **Check engine** pill that appears on the dashboard when the light is on). The screen reads the check-engine status, the *stored* codes (03), the *pending* codes (07) and the *permanent* codes (0A), and shows a plain-language name for the common ones. Reading changes nothing.
- **Clear codes** needs two taps within 6 seconds. It erases the stored codes and freeze-frame data and resets the emissions readiness checks. Permanent codes stay until the fault is really fixed. Fix the cause first, otherwise the light returns.
- It works while driving too, but read the codes first: clearing also erases the freeze-frame data that shows what the engine was doing when the fault happened.
- **Other control units:** on the same screen, **Scan modules** probes the CAN addresses (700-7F7) with a harmless TesterPresent request, and reads the codes (UDS service 19) of every unit that answers, such as ABS or the instrument cluster. It is strictly read-only: nothing is written, no diagnostic session is opened, and nothing can be cleared on those units. Names are shown only for a few typical Toyota addresses; otherwise match the address with the service manual.

## Google Drive setup (one time, needs a Google Cloud project)
Google only lets an app read Drive if the app is registered, otherwise sign-in fails with `UnregisteredOnApiConsole`. It is free and takes about 10 minutes, in a browser:
1. Open https://console.cloud.google.com and create a project (for example "Cruiser Dash").
2. *APIs & Services > Library*: enable **Google Drive API**.
3. *APIs & Services > OAuth consent screen*: user type **External**, fill in an app name and your email, add the scopes `.../auth/drive.readonly` and `.../auth/drive.file`, and add your own Google account under **Test users**. Leave the app in *Testing*.
4. *APIs & Services > Credentials > Create credentials > OAuth client ID*: type **Android**, package name `za.lc79.dash`, and the SHA-1 fingerprint of the key the APK is signed with (`keytool -list -v -keystore ~/.android/debug.keystore -storepass android`). The released APKs use the SHA-1 `6B:17:16:98:75:6F:E9:79:8B:B6:EC:DF:10:D8:16:B0:1E:2A:11:3B`.
5. On the radio tap **Sign in** again (accept the permission screen again after an update that adds scopes). No app update is needed.
6. **Uploads:** when you tap Export the file is saved to Downloads and also uploaded to the Drive folder in Settings > Google Drive > *Uploads folder* (default `cruiser/logs`; switch it off with the toggle). With the debug tools on, crash records and the start log are uploaded by themselves. The background recordings (the daily graph recordings and the automatic trip files) are uploaded to `recordings/` and `trips/` inside that folder once each file is finished (every 10 minutes it checks; a few MB a day); **Upload now** in Settings sends everything straight away, the day in progress included. Switch it off with the *Auto-upload* toggle. The app only sees Drive folders it created itself, so it makes its own `cruiser/logs`; an existing folder of the same name made by hand is not used.

## Releases and updating the app
Releases are published on GitHub as `vN` with the APK attached, and the app updates itself from them.
- **Publish** (on the machine that holds the signing key): commit, then `scripts/release.sh 27 "what changed"`. It runs the tests, builds the release APK with version number 27, tags `v27` and creates the GitHub release.
- **Update** (on the radio): Settings > *Software update*. The app checks by itself every 6 hours and the logo (or the settings button) on the dashboard gets an amber **Update** badge. Tap **Check now**, then **Download**, then **Install**. The first time, Android asks you to allow installs from this app.
- **Private repository:** the radio needs a read-only token to see the releases. In GitHub: *Settings > Developer settings > Personal access tokens > Fine-grained tokens*, repository access **only this repository**, permission **Contents: read-only**. Switch the debug tools on (below) and type it into the *Token* field under *Software update* (it stays on the device). A public repository needs no token.
- Android only installs an update that is signed with the same key as the installed app, so keep using the same key.

## Debug tools
Logs, exports and probes are hidden in normal use. To show them, open Settings, scroll to the bottom and tap the version line **five times** quickly. They stay on until you tap **Hide debug** there. They add:
- a *Debug* card in Settings: crash and start logs, OBD log and scans, Maps log, radio probe, system file export, developer options;
- the log and Export button on the Wi-Fi and phone screens, and **Log** on the navigation screen;
- the OBD log when you tap the OBD or shunt icon, or long-press the logo;
- the repository and token fields under *Software update*, and the fuel formula on the fuel screen.

## Build
Needs JDK 17 and the Android SDK 34 (set `sdk.dir` in `local.properties`).

    ./gradlew testDebugUnitTest assembleRelease

The release build is minified and debug-signed (sideloaded on the radio). **Keep the same signing key between builds**, or Android will refuse to update the installed app and you would have to uninstall it (losing its saved settings). Tests include Robolectric screenshots; set `SHOT_DIR` to write PNGs.

## Secrets
There are none in the repository or in the APK. The Victron MAC and key, the Wi-Fi password and the Google sign-in are all entered on the device and stay in its private app storage.

## Layout
`app/src/main/kotlin/za/lc79/dash`: `data/` (OBD, Victron, fuel, trips, recorder), `nav/` (Maps listener, Drive sync, planner), `settings/`, `wifi/`, `ui/` (Compose screens). `AppGraph` owns every long-running source; `DashService` keeps it alive.

## Licence
Copyright (C) 2026 l3ok. Cruiser Dash is free software under the **GNU General Public License v3.0** (see `LICENSE`): you may use, change and share it, but any version you distribute must stay open source under the same licence, and comes with no warranty.

- The Toyota and Land Cruiser names and logo belong to Toyota. They are **not** covered by this licence, and this project is not affiliated with or endorsed by Toyota.
- The Saira font (`app/src/main/res/font`) is under its own licence, the SIL Open Font License 1.1 (`licenses/Saira-OFL.txt`).
- The Android and Compose libraries it uses are Apache 2.0, which is compatible with the GPL v3.
- It reads data from a car's computer and controls nothing in the vehicle, but do not rely on it for safety; use at your own risk.
