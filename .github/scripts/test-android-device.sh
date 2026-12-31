#!/usr/bin/env bash
# Run only on a fresh, disposable GitHub-hosted runner. Never select a developer's connected device.
set -euo pipefail

[[ "${RUNNER_ENVIRONMENT:-}" == github-hosted && "${RUNNER_OS:-}" == Linux ]]
: "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
export ANDROID_AVD_HOME="$RUNNER_TEMP/featured-avd"
mkdir -p "$ANDROID_AVD_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
image='system-images;android-35;google_apis;x86_64'
if [[ ! -w /dev/kvm ]]; then
    sudo chgrp "$(id -gn)" /dev/kvm
    sudo chmod g+rw /dev/kvm
fi
sdkmanager "emulator" "$image"
avdmanager create avd --name featured --device pixel_6 --package "$image" <<<no
export ANDROID_SERIAL=emulator-5554
adb start-server
emulator -avd featured -port 5554 -accel on -gpu swiftshader -no-window -no-audio \
    -no-boot-anim -no-snapshot -no-metrics > "$RUNNER_TEMP/emulator.log" 2>&1 &
emulator_pid=$!
trap 'adb emu kill >/dev/null 2>&1 || true' EXIT
if ! timeout 300 bash -c 'adb wait-for-device && until adb shell getprop sys.boot_completed | grep -q 1; do sleep 2; done'; then
    tail -100 "$RUNNER_TEMP/emulator.log"
    exit 1
fi
kill -0 "$emulator_pid"
# Installation can outlast the default screen timeout. Clipboard reads require an awake,
# unlocked display even if Compose can still dispatch semantics actions in a background window.
# This AVD is discarded with the hosted runner. Keep its display on for the entire 20-minute step.
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
    adb shell settings put global "$setting" 0
done

# Gradle runs the configured AndroidJUnitRunner. Keep the fixture APK on this runner only.
# Only one suite at a time may install an app or change the focused window on this AVD.
if ! ./gradlew --no-parallel --continue :providers:firebase:connectedDebugAndroidTest :sample:android-app:connectedDebugAndroidTest; then
    # Capture window state and denial counts only. Never print the clipboard or an unfiltered log.
    adb shell dumpsys power | grep -E 'mWakefulness=|mIsPowered=|mStayOn=' || true
    adb shell dumpsys window | grep -E 'mCurrentFocus=|mFocusedApp=|mShowingLockscreen=' || true
    adb logcat -d -s ClipboardService | awk '/Denying clipboard access/ { n++ } END { print "Clipboard access denials:", n+0 }' || true
    exit 1
fi
python3 -B - <<'PY'
from pathlib import Path
from xml.etree import ElementTree

for project, suite in (("providers/firebase", "OfflineFirebaseSdkTest"), ("sample/android-app", "CheckoutUiTest")):
    reports = Path(project, "build/outputs/androidTest-results/connected")
    tests = [case for result in reports.rglob("TEST-*.xml")
             for case in ElementTree.parse(result).iter("testcase")
             if case.get("classname", "").endswith("." + suite)]
    if not tests or any(any(case.find(tag) is not None for tag in ("skipped", "failure", "error")) for case in tests):
        raise SystemExit(f"Missing, skipped or failed {suite} under {reports}")
    print(f"PASS {suite} ({len(tests)} tests)")
PY
