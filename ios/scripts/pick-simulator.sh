#!/bin/bash
# Prints the UDID of the newest available iPhone simulator (Pro Max: the size the App Store wants screenshots in).
set -euo pipefail
xcrun simctl list devices available -j | python3 -c '
import json, re, sys
devs = json.load(sys.stdin)["devices"]
best = None
for runtime, items in devs.items():
    m = re.search(r"iOS-(\d+)-(\d+)", runtime)
    if not m:
        continue
    ver = (int(m.group(1)), int(m.group(2)))
    for d in items:
        if re.fullmatch(r"iPhone \d+ Pro Max", d["name"]):
            key = (ver, d["name"])
            if best is None or key > best[0]:
                best = (key, d["udid"])
if not best:
    sys.exit("No iPhone simulator found")
print(best[1])
'
