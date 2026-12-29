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
run_tests() {
  local mode="$1" count="$2"
  shift 2
  xcodebuild test "${args[@]}" -configuration "$mode" -destination "id=$device" -parallel-testing-enabled NO \
    -only-testing:iosAppUITests/CheckoutPolicyTests "$@" -resultBundlePath "$work/$mode.xcresult"
  xcrun xcresulttool get test-results summary --path "$work/$mode.xcresult" | python3 -c '
import json, sys
report = json.load(sys.stdin)
if report["passedTests"] < int(sys.argv[1]) or report["failedTests"] or report["skippedTests"]:
    sys.exit(f"Expected at least {sys.argv[1]} passing tests: {report}")
' "$count"
  if [[ -n "${CHECKOUT_UI_ATTACHMENTS:-}" ]]; then
    xcrun xcresulttool export attachments --path "$work/$mode.xcresult" --output-path "$CHECKOUT_UI_ATTACHMENTS/$mode"
  fi
}

run_tests Debug 10 -only-testing:iosAppTests/FeatureFlagsCombineTests
run_tests Release 1
xcodebuild build "${args[@]}" -configuration Release -destination 'generic/platform=iOS'
python3 scripts/verify-sample-policies.py --apple-products "$work/build/Build/Products"
