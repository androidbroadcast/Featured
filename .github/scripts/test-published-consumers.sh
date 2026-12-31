#!/usr/bin/env bash
# Resolve both plugin IDs, the BOM and libraries into a new Gradle home. No release keys required.
set -euo pipefail

version=$(cd scripts && python3 -B -c 'from pathlib import Path; from candidate_version import read_version; print(read_version(Path("..")))')
[[ "$version" != *-SNAPSHOT ]]
[[ "$(uname -m)" = arm64 && "$(uname -s)" = Darwin ]]
export GRADLE_USER_HOME
GRADLE_USER_HOME=$(mktemp -d)
echo "Checking Featured $version from Maven Central"
xcodebuild -version
java --version

python3 -B scripts/check-consumer.py --central --ios --compatibility \
  --minimum-xcode /Applications/Xcode_26.4.1.app/Contents/Developer

# Allocate a private simulator using the same installed runtime as an available iPhone.
read -r runtime model < <(xcrun simctl list devices available --json | python3 -c '
import json, sys
for runtime, devices in reversed(list(json.load(sys.stdin)["devices"].items())):
    if ".iOS-" in runtime:
        for device in devices:
            if "iPhone" in device["name"] and device.get("deviceTypeIdentifier"):
                print(runtime, device["deviceTypeIdentifier"])
                sys.exit(0)
sys.exit("No iOS simulator runtime")
')
device=$(xcrun simctl create "Featured $version" "$model" "$runtime")
trap 'xcrun simctl shutdown "$device" || true; xcrun simctl delete "$device"' EXIT
xcrun simctl bootstatus "$device" -b
echo "Testing $model on $runtime"
python3 -B scripts/verify-application-policies.py --central --ios --simulator-udid "$device"
python3 -B scripts/verify-application-policies.py --central --ios --simulator-udid "$device" --ir
python3 -B scripts/check-central-cache.py --gradle-home "$GRADLE_USER_HOME" --ios
