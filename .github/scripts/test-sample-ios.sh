#!/usr/bin/env bash
# Run in a clean CI checkout. The marker control temporarily changes the sample flag.
set -euo pipefail

settings=sample/feature-checkout/build.gradle.kts
work=$(mktemp -d)
cp "$settings" "$work/checkout.gradle.kts"
trap 'cp "$work/checkout.gradle.kts" "$settings"; rm -rf "$work"' EXIT
generate=(./gradlew --max-workers=2 :sample:feature-checkout:generateXcconfig)
"${generate[@]}"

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

marker='New checkout is enabled'
inspect_marker() {
  local executable="$work/build/Build/Products/$1-iphonesimulator/Featured.app/Featured"
  xcrun strings "$executable" > "$work/strings.txt"
}
inspect_marker Debug
grep -F "$marker" "$work/strings.txt"
build_release() {
  xcodebuild build "${args[@]}" -configuration Release -destination 'generic/platform=iOS Simulator'
  inspect_marker Release
}
build_release
if grep -F "$marker" "$work/strings.txt"; then exit 1; fi

python3 - "$settings" <<'PY'
from pathlib import Path
import sys
settings = Path(sys.argv[1])
content = settings.read_text()
flag = 'boolean("new_checkout", default = false)'
if content.count(flag) != 1:
    sys.exit("Expected a disabled checkout flag")
# An enabled Boolean can no longer promise Android's disabled branch will be discarded.
discard = '            discard("dev.androidbroadcast.featured.sample.checkout.NewCheckoutDisabledBranch")\n'
if content.count(discard) != 1:
    sys.exit("Expected the sample checkout discard rule")
settings.write_text(content.replace(flag, flag.replace("false", "true")).replace(discard, ""))
PY
"${generate[@]}"
build_release
grep -F "$marker" "$work/strings.txt"
cp "$work/checkout.gradle.kts" "$settings"
"${generate[@]}"
