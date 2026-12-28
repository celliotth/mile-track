#!/bin/bash
# A pretend drive: moves the simulator's GPS along a road while LocalMiles is in the background,
# with a red light and an app restart on the way, then checks that one trip was saved.
# Usage: scripts/drive.sh <simulator-udid> <path to LocalMiles.app> <output folder>
set -euo pipefail
UDID="$1"; APP="$2"; OUT="$3"
BUNDLE=me.crcdigital.localmiles
A=37.2000,-93.2800; B=37.2270,-93.2800; C=37.2540,-93.2800   # two legs of 3.0 km
mkdir -p "$OUT"
say() { echo "$(date +%H:%M:%S)  $*"; }
# Standing still: a real GPS keeps wandering by a meter or so. $2 is in units of 10 seconds.
stand() { for i in $(seq "$2"); do xcrun simctl location "$UDID" set "${1}$((i % 2)),-93.2800"; sleep 10; done; }
background() { xcrun simctl launch "$UDID" com.apple.Preferences >/dev/null; }

xcrun simctl boot "$UDID" 2>/dev/null || true
xcrun simctl bootstatus "$UDID" -b >/dev/null
xcrun simctl uninstall "$UDID" "$BUNDLE" 2>/dev/null || true
xcrun simctl install "$UDID" "$APP"
xcrun simctl privacy "$UDID" grant location-always "$BUNDLE"
xcrun simctl privacy "$UDID" grant motion "$BUNDLE"
xcrun simctl location "$UDID" set "$A"

# The app's folder can move on its first launch, so look it up again each time it is needed.
data() { xcrun simctl get_app_container "$UDID" "$BUNDLE" data; }
# The app's own settings file; "simctl spawn defaults" only sees the simulator's.
detection_log() { plutil -p "$(data)/Library/Preferences/$BUNDLE.plist"; }
xcrun simctl launch "$UDID" "$BUNDLE" >/dev/null; sleep 5
xcrun simctl terminate "$UDID" "$BUNDLE"; sleep 2
FILES="$(data)/Library/Application Support/LocalMiles"
mkdir -p "$FILES"
echo '{"drives":[],"places":[],"settings":{"onboarded":true,"stopTimeoutMinutes":3}}' > "$FILES/data.json"

say "Parked, app opened and then put in the background"
xcrun simctl launch "$UDID" "$BUNDLE" >/dev/null; sleep 5
background; sleep 10
# Stop early if the app didn't take the settings above.
xcrun simctl io "$UDID" screenshot "$OUT/10-start.png" >/dev/null 2>&1
if ! detection_log | grep -q "Watching for drives"; then
  echo "LocalMiles isn't tracking"; detection_log || true; ls -laR "$(data)/Library/Application Support" "$(data)/Library/Preferences"; exit 1
fi
sleep 80
say "Driving 3 km"
xcrun simctl location "$UDID" start --speed=20 --interval=1 "$A" "$B"; sleep 155
say "Red light"
stand 37.2270 4
say "Driving 3 km more; the app is closed and reopened on the way"
xcrun simctl location "$UDID" start --speed=20 --interval=1 "$B" "$C"; sleep 60
xcrun simctl terminate "$UDID" "$BUNDLE"; sleep 5
xcrun simctl launch "$UDID" "$BUNDLE" >/dev/null; sleep 5
background; sleep 85
say "Parked"
stand 37.2540 25

xcrun simctl launch "$UDID" "$BUNDLE" >/dev/null; sleep 6
xcrun simctl io "$UDID" screenshot "$OUT/20-after-drive.png" >/dev/null
xcrun simctl terminate "$UDID" "$BUNDLE"; sleep 3
echo "---- detection log ----"
detection_log || true
echo "---- trips ----"
python3 - "$(data)/Library/Application Support/LocalMiles/data.json" <<'P'
import json, sys
drives = json.load(open(sys.argv[1])).get("drives", [])
for d in drives:
    print(f'{d["distanceMiles"]:.2f} mi, {(d["endTimeMillis"] - d["startTimeMillis"]) / 60000:.1f} min, {d["startLatitude"]:.4f} to {d["endLatitude"]:.4f}')
want = 6.0 / 1.609344
if len(drives) != 1 or abs(drives[0]["distanceMiles"] - want) > want * 0.08:
    sys.exit(f"Expected one trip of about {want:.2f} mi")
print("One trip with the right miles")
P
