#!/usr/bin/env bash
# Run the real preparation script as a child; accept only the two expected early failures.
set -euo pipefail
[ "$#" -eq 1 ] && [ -n "$1" ] || { echo 'Usage: bash scripts/probe-android-r8-setup.sh EVIDENCE_ROOT' >&2; exit 2; }
root=$1
mkdir -p -- "$root"
root=$(cd "$root" && pwd -P)
work=$(mktemp -d "${TMPDIR:-/tmp}/featured-r8-probes.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
work=$(cd "$work" && pwd -P)
mkdir "$work/sdk" "$work/bin"
cat > "$work/bin/sdkmanager" <<'PROBE'
#!/usr/bin/env bash
printf '%s\n' "$@" > "$SDK_PROBE_ARGS"
echo SDK_INSTALL_PROBE_368 >&2
exit 73
PROBE
chmod +x "$work/bin/sdkmanager"
sha=$(git rev-parse HEAD)
verify() {
    local label=$1 expected=$2 stage=$3 rc=0
    shift 3
    local out="$root/$label"
    (
        export ANDROID_HOME="$work/sdk" ANDROID_SDK_ROOT="$work/sdk"
        if [ "$label" = install-failure ]; then
            export PATH="$work/bin:$PATH" SDK_PROBE_ARGS="$work/sdkmanager.args"
            resolved=$(command -v sdkmanager) || exit 1
            [ "$resolved" = "$work/bin/sdkmanager" ] || exit 1
            printf '%s\n' "$resolved" > "$root/$label-precheck.txt"
        fi
        printf 'ANDROID_HOME=%q ANDROID_SDK_ROOT=%q ' "$ANDROID_HOME" "$ANDROID_SDK_ROOT"
        if [ "$label" = install-failure ]; then
            printf "PATH=%q:\$PATH SDK_PROBE_ARGS=%q " "$work/bin" "$SDK_PROBE_ARGS"
        fi
        printf 'bash scripts/prepare-android-r8.sh --out %q' "$out"
        for arg in "$@"; do printf ' %q' "$arg"; done
        printf '\n'
        bash scripts/prepare-android-r8.sh --out "$out" "$@"
    ) > "$root/$label-child.stdout" 2> "$root/$label-child.stderr" || rc=$?
    printf '%s\n' "$rc" > "$root/$label-child.rc"
    if [ "$rc" -ne "$expected" ]; then
        printf '%s: unexpected child exit %s (wanted %s)\n' "$label" "$rc" "$expected" >&2
        cat "$root/$label-child.stderr" >&2
        exit 1
    fi
    test "$(cat "$out/exit-code.txt")" = "$expected"
    grep -Fx "sha=$sha" "$out/manifest.txt"
    grep -Fx "run_id=${GITHUB_RUN_ID:-local}" "$out/manifest.txt"
    grep -Fx "run_attempt=${GITHUB_RUN_ATTEMPT:-local}" "$out/manifest.txt"
    grep -Fx "stage=$stage" "$out/manifest.txt"
    grep -F "$work/sdk/platforms/android-36/android.jar" "$out/stderr.log"
    if [ "$label" = install-failure ]; then
        test "$(cat "$out/stages.txt")" = "$(printf 'sdk-check\nsdk-install')"
        test "$(cat "$out/sdkmanager-path.txt")" = "$work/bin/sdkmanager"
        cp "$work/sdkmanager.args" "$out/sdkmanager.args"
        grep -Fx 'platforms;android-36' "$out/sdk-missing.txt"
        grep -Fx 'platforms;android-36' "$out/sdkmanager.args"
        grep -Fx SDK_INSTALL_PROBE_368 "$out/stderr.log"
    else
        test "$(cat "$out/stages.txt")" = sdk-check
        test ! -e "$out/sdkmanager-path.txt"
    fi
    test ! -e "$out/matrix"
    printf 'PASS %s: stage=%s child exit=%s\n' "$label" "$stage" "$rc"
}

verify early-failure 2 sdk-check
verify install-failure 73 sdk-install --install-missing
