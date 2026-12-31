#!/bin/bash
# Screenshots of the demo build in the simulator, with made-up trips.
# Usage: scripts/screenshots.sh <simulator-udid> <path to LocalMiles.app> <output folder>
set -euo pipefail
UDID="$1"; APP="$2"; OUT="$3"
BUNDLE=me.crcdigital.localmiles
mkdir -p "$OUT"
xcrun simctl boot "$UDID" 2>/dev/null || true
xcrun simctl bootstatus "$UDID" -b
xcrun simctl status_bar "$UDID" override --time "9:41" --batteryState charged --batteryLevel 100 --cellularBars 4 --wifiBars 3 || true
xcrun simctl install "$UDID" "$APP"

shot() {
  local name="$1"; shift
  xcrun simctl terminate "$UDID" "$BUNDLE" 2>/dev/null || true
  xcrun simctl launch "$UDID" "$BUNDLE" -demo "$@" >/dev/null
  sleep 6
  xcrun simctl io "$UDID" screenshot "$OUT/$name.png" >/dev/null
  echo "Saved $name.png"
}

shot 01-driving
shot 02-trips -tab Trips
shot 03-trip -tab Trips -screen trip
shot 04-summary -tab Summary
shot 05-places -tab Places
shot 06-settings -tab Settings
shot 07-rules -tab Trips -screen rules
shot 08-export -tab Summary -screen export
shot 13-rates -tab Summary -screen rates
shot 14-add-rate -tab Summary -screen addrate
shot 09-welcome -screen welcome
shot 10-driving-dark -look dark
shot 11-summary-dark -tab Summary -look dark
shot 12-settings-dark -tab Settings -look dark
