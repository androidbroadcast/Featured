#!/usr/bin/env bash
# Check or provision the SDK, publish to isolated Maven Local, then run the R8 matrix.
set -euo pipefail

usage() {
    echo 'Usage: bash scripts/prepare-android-r8.sh --out NEW_DIRECTORY [--install-missing]' >&2
    exit 2
}
[ "$#" -ge 2 ] && [ "$1" = --out ] && [ -n "$2" ] || usage
out=$2
shift 2
install=false
if [ "$#" -eq 1 ] && [ "$1" = --install-missing ]; then
    install=true
elif [ "$#" -ne 0 ]; then
    usage
fi

mkdir -p "$(dirname -- "$out")"
mkdir -- "$out"
out=$(cd "$out" && pwd -P)
sha=$(git rev-parse HEAD)
repo=
stage="sdk-check"
record_stage() {
    stage=$1
    printf 'sha=%s\nrun_id=%s\nrun_attempt=%s\nstage=%s\n' \
        "$sha" "${GITHUB_RUN_ID:-local}" "${GITHUB_RUN_ATTEMPT:-local}" "$stage" > "$out/manifest.txt"
    printf '%s\n' "$stage" >> "$out/stages.txt"
}
finish() {
    rc=$?
    trap - EXIT
    set +e
    printf '%s\n' "$rc" > "$out/exit-code.txt"
    printf 'stage=%s exit=%s\n' "$stage" "$rc" >> "$out/stdout.log"
    if [ "$rc" -ne 0 ]; then
        printf 'Android R8 setup failed: stage=%s exit=%s; see %s\n' "$stage" "$rc" "$out" >&2
        printf 'Android R8 setup failed: stage=%s exit=%s; see %s\n' "$stage" "$rc" "$out" >&4
        tail -n 25 "$out/stderr.log" >&4
    fi
    if [ -n "$repo" ]; then
        rm -rf -- "$repo"
    fi
    exit "$rc"
}
record_stage sdk-check
exec 3>&1 4>&2 > "$out/stdout.log" 2> "$out/stderr.log"
trap finish EXIT

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$sdk" ]; then
    echo 'Set ANDROID_HOME or ANDROID_SDK_ROOT to the SDK directory (requires platforms/android-36/android.jar).' >&2
    exit 2
fi
if [ ! -d "$sdk" ]; then
    printf 'Missing SDK directory %s (requires platforms/android-36/android.jar)\n' "$sdk" >&2
    exit 2
fi
sdk=$(cd "$sdk" && pwd -P)
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
tool="$sdk/build-tools/37.0.0/dexdump"
check_sdk() {
    missing=()
    if [ ! -r "$sdk/platforms/android-36/android.jar" ]; then
        echo "Missing $sdk/platforms/android-36/android.jar" >&2
        missing+=("platforms;android-36")
    fi
    if [ ! -r "$sdk/platforms/android-37.0/android.jar" ] && [ ! -r "$sdk/platforms/android-37/android.jar" ]; then
        echo "Missing $sdk/platforms/android-37.0/android.jar (or platforms/android-37/android.jar)" >&2
        missing+=("platforms;android-37.0")
    fi
    if [ ! -f "$tool" ] || [ ! -x "$tool" ]; then
        echo "Missing executable $tool" >&2
        missing+=("build-tools;37.0.0")
    fi
}
run() {
    printf 'COMMAND:'
    printf ' %q' "$@"
    printf '\n'
    "$@"
}
check_sdk
if [ "${#missing[@]}" -gt 0 ]; then
    if [ "$install" = false ]; then
        exit 2
    fi
    record_stage sdk-install
    printf '%s\n' "${missing[@]}" > "$out/sdk-missing.txt"
    sdk_bin="$sdk/cmdline-tools/latest/bin"
    sdkmanager=$(PATH="${PATH:+$PATH:}$sdk_bin" type -P sdkmanager) || {
        lookup_rc=$?
        printf 'sdkmanager not found in PATH or %s; install Android SDK Command-line Tools or add sdkmanager to PATH.\n' \
            "$sdk_bin" >&2
        exit "$lookup_rc"
    }
    printf '%s\n' "$sdkmanager" > "$out/sdkmanager-path.txt"
    run "$sdkmanager" --sdk_root="$sdk" --install "${missing[@]}"
    record_stage sdk-recheck
    check_sdk
    if [ "${#missing[@]}" -gt 0 ]; then
        exit 2
    fi
fi
printf 'SDK: %s\ndexdump: %s\n' "$sdk" "$tool"
record_stage unittest
run python3 -B -m unittest discover -s scripts/tests
record_stage publish
repo=$(mktemp -d "${TMPDIR:-/tmp}/featured-r8-maven.XXXXXXXX")
run ./gradlew --no-daemon --console=plain --init-script .github/scripts/maven-local.init.gradle.kts \
    -Dmaven.repo.local="$repo" --max-workers=3 \
    :core:publishToMavenLocal :featured-gradle-plugin:publishToMavenLocal :featured-compiler-plugin:publishToMavenLocal \
    :featured-overrides:publishToMavenLocal :featured-testing:publishToMavenLocal
record_stage matrix
run python3 -B scripts/verify-android-r8.py --repo "$repo" --out "$out/matrix" --dexdump "$tool"
record_stage complete
printf 'PASS Android R8 preparation and matrix; evidence: %s\n' "$out" >&3
