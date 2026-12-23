#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
output=sample/shared/build/ir-proof
mkdir -p "$output"
for mode in off on; do
    args=(--build-cache)
    if [[ "$mode" == off ]]; then args+=(-PskipFeaturedIr); fi
    ./gradlew :sample:shared:jvmTest "${args[@]}"
    javap -c -classpath sample/shared/build/classes/kotlin/jvm/test \
        dev.androidbroadcast.featured.sample.CompilerProbeKt > "$output/$mode.txt"
    grep -q 'Function0.invoke' "$output/$mode.txt"
    grep -q 'isNewCheckoutEnabled' "$output/$mode.txt"
    grep -q 'isRestrictedEnabled' "$output/$mode.txt"
done
grep -q 'invokestatic.*testFixed' "$output/off.txt"
grep -q 'iconst_0' "$output/on.txt"
if grep -q 'invokestatic.*testFixed' "$output/on.txt"; then
    echo 'Forced getter still called with IR enabled' >&2
    exit 1
fi
