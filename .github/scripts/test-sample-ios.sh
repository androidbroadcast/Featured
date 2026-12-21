#!/usr/bin/env bash
set -euo pipefail
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
args=(-project iosApp/iosApp.xcodeproj -scheme iosApp -derivedDataPath "$work/build" CODE_SIGNING_ALLOWED=NO)
if [[ -n "${SIMLOCK_IOS_DEVICE_SET:-}" ]]; then
  args+=("-DVTSimulatorSetLocation=$SIMLOCK_IOS_DEVICE_SET")
fi
device=${IOS_SIMULATOR_UDID:-}
if [[ -z "$device" ]]; then
  device=$(xcrun simctl list devices available --json | python3 -c '
import json, sys
for runtime, devices in reversed(list(json.load(sys.stdin)["devices"].items())):
    if ".iOS-" in runtime:
        for device in devices:
            if "iPhone" in device["name"]:
                print(device["udid"])
                sys.exit(0)
sys.exit("No available iPhone simulator")
')
fi
xcodebuild test "${args[@]}" -destination "id=$device" -parallel-testing-enabled NO \
  -only-testing:iosAppTests/FeatureFlagsCombineTests -resultBundlePath "$work/tests.xcresult"
xcrun xcresulttool get test-results summary --path "$work/tests.xcresult" | python3 -c '
import json, sys
report = json.load(sys.stdin)
if report["passedTests"] < 5 or report["failedTests"] or report["skippedTests"]:
    sys.exit(f"Expected all five Combine tests to execute: {report}")
'

xcodebuild build "${args[@]}" -configuration Release -destination 'generic/platform=iOS Simulator'
