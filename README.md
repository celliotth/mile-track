# MileTrack

On-device Android mileage tracker (MileIQ-style) for sideloading on two phones. **No backend, no accounts, no cloud** — trips live in local Room/SQLite.

## Features (MVP)

- Foreground-service GPS tracking with **Activity Recognition** (`IN_VEHICLE`) and speed-based drive detection
- Trip end **notification** with Personal / Business actions; classify in the drive list (buttons or swipe-to-delete)
- Room storage: coordinates, times, filtered distance, geocoded addresses (with coordinate fallback)
- **Named places** + **classification rules** (premium-flagged; enabled in this sideload build)
- Rule suggestions after repeated classifications; optional **work-hours** rule
- **CSV export** (IRS-style columns + personal/business totals + deduction estimate)
- Manual add/edit/delete drives, monthly summary, settings (units, stop timeout, mileage rate)
- Boot restart of tracking when enabled

## Requirements

- Android **8.0+** (API 26+), tested target SDK 35
- Android Studio or JDK 17 + Android SDK for local builds

## Build

```bash
export ANDROID_HOME=~/android-sdk   # or your SDK path
./gradlew test assembleDebug
```

**Debug APK:** `app/build/outputs/apk/debug/app-debug.apk`

## Sideload on two phones

1. Copy `app-debug.apk` to each phone (USB, email, Drive, etc.).
2. On each device: **Settings → Security** → allow installs from your transfer source (if prompted).
3. Open the APK and install (debug build; no Play Protect signing).
4. Open MileTrack once and complete setup below on **each** phone independently (data does not sync between devices).

### Permissions to grant (each phone)

1. **Location → Allow all the time** (required for background drive detection on Android 10–15).
2. **Physical activity** (Activity Recognition).
3. **Notifications** (Android 13+).
4. In **Settings** tab → **Request ignore battery optimizations** and **Open app settings** to disable OEM battery killers for MileTrack.
5. Leave the **“Tracking drives”** foreground notification visible while tracking is on.

## Using the app

| Tab | Purpose |
|-----|---------|
| **Drives** | Trip list, classify, swipe to delete, tap to edit |
| **Summary** | Current month totals + export month CSV |
| **Places** | Save Home/Office/client coordinates for rules |
| **Settings** | Timeouts, IRS rate, work hours, export last 30 days, permission help |

**Rules:** Drives → rule icon → accept suggestions or enable place-based rules.

## GPX / mock-location testing

1. Enable **Developer options** → **Select mock location app** → pick a mock-location tool (or Android Studio **Extended Controls → Location** while USB-debugging).
2. Replay a GPX route or send points every few seconds while speed > ~9 mph to start a drive.
3. Stop updates or drop speed to 0 for longer than **stop timeout** (default 5 minutes) to end the drive.
4. Confirm a classification notification and a new row in **Drives**.

**Activity testing:** Driving in a real vehicle is the most reliable signal; mock GPS alone still works via speed thresholds.

Unit tests feed **simulated GPS sequences** in `app/src/test/.../DriveDetectionEngineTest.kt` without a device.

## Freemium structure

`EntitlementManager` gates premium features (`CLASSIFICATION_RULES`, `WORK_HOURS_RULE`, `ADVANCED_REPORTS`, `RULE_SUGGESTIONS`). This MVP sets `forcePremium = true` for sideload testing; set `false` before Play billing integration.

## Project layout

```
app/src/main/java/com/miletrack/app/
  domain/detection/   # DriveDetectionEngine, GpsDistanceFilter
  domain/rules/       # RulesEngine
  domain/export/      # CsvExporter
  tracking/           # Foreground service, boot, notifications
  data/               # Room, repository, settings
  ui/                 # Jetpack Compose screens
```

## Tests

```bash
./gradlew test
```

Covers drive detection, distance filtering, rules engine, and CSV output.

## Known limitations (MVP)

- No Google Play billing; premium is hard-enabled for sideload.
- **Merge drives:** supported in `DriveRepository.mergeDrives()` but no UI yet — edit/delete or manual add as a workaround.
- Geocoder needs network on many devices; offline shows lat/long.
- No multi-device sync (by design).
- Short trips under **0.1 mi** are discarded.
- OEM-specific battery policies may still pause GPS until the user allowlists the app.

## License

Private MVP for household use; add license before public Play release.