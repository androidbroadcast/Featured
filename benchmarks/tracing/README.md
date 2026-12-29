# Counting explicit reads in a QA session

The [prototype](model/ReadTrace.kt) wraps a call that the QA host selects. It uses
the generated model, launchers, timing loop and allocation counters from the
[#377 benchmark](https://github.com/androidbroadcast/Featured/issues/377).
Only the benchmark and a Desktop test compile the tracer. Consumer libraries and
the application plugin have no tracing hooks.

```kotlin
val trace = ReadTrace()
val limit = trace.read(CheckoutFlags.maxItems.key, ReadTrace.Kind.Live) {
    values.getMaxItems()
}
```

Create one instance per session on a single thread. A count means the application
entered that wrapped call site. An exception in the block still counts as an attempt.
Choose `Snapshot` for a getter on a full snapshot or `Group` for access to a projected
group. Creating a snapshot, internal group projection, opening the inspector, reading
a diagnostic frame and previewing an override do not increment those counts.
Unwrapped callers are invisible.

By default, the first 64 keys have three counters each. New keys above the limit
increment `dropped`. A separate `sampleEvery` option defaults to zero. Setting it to
100 retains the last eight samples across all keys with up to three caller names.
The structure holds no configuration values or account information. Keep the trace
local, call `clear()` to reset counters and sites, and discard it on account changes.
Concurrent writers need synchronization and separate performance measurements.

## Reproduce

Use the [isolated Maven repository](../../docs/specs/2.0-alpha04/verification.md)
from the same checkout. Set `ANDROID_SERIAL` to an available device. Run on an
otherwise idle machine, with build output outside the checkout.

```sh
out="$(mktemp -d)"
python3 -B benchmarks/runtime.py --trace-repo "$repo" --platform both --sizes 50 \
  --build-only --out "$out/build"
python3 -B benchmarks/runtime.py --built "$out/build/projects" --platform jvm \
  --sizes 50 --forks 5 --out "$out/desktop"
python3 -B benchmarks/runtime.py --built "$out/build/projects" --platform android \
  --device "$ANDROID_SERIAL" --transport adb --sizes 50 --forks 3 --out "$out/device"
python3 -B benchmarks/summarize.py "$out/desktop/jvm.csv"
python3 -B benchmarks/summarize.py "$out/device/android.csv"
./gradlew :sample:desktop:jvmTest --tests '*explicitCallSitesExcludeInspectorAndResetPreviews*'
python3 -B scripts/verify-flag-removal.py --repo "$repo"
python3 -B scripts/verify-flag-removal.py --repo "$repo" --ir
```

The Desktop test opens the real inspector, performs three live reads, two full
snapshot reads, one group read and an override edit with a reset preview. It checks
the three independent counts, bounded retention and clearing. The two removal
checks inspect separate optimized applications with and without IR. The benchmark
itself must retain the experimental code to time it.

## Observations

Each process ran eight warmup rounds and seven measured rounds of 100,000 reads
of the same generated Int getter. The table gives median nanoseconds and reported
allocated bytes per operation. The unwrapped getter is the baseline. Each entry
in a measurement column is **ns / bytes**.

| Runtime | Reader | Unwrapped | Counter | Stack every 100 |
| --- | --- | ---: | ---: | ---: |
| Linux JVM 17 | Live | 58.48 / 64 | 41.46 / 64 | 169.80 / 238.56 |
| Linux JVM 17 | Snapshot | 48.06 / 40 | 44.16 / 40 | 178.19 / 214.56 |
| Android API 24 x86 emulator | Live | 2702.07 / 55.97 | 3438.09 / 55.96 | 11951.66 / 307.43 |
| Android API 24 x86 emulator | Snapshot | 2348.04 / 39.97 | 3260.59 / 39.99 | 11662.23 / 291.44 |
| Kotlin/Native | Both | Unavailable | Unavailable | Unavailable |

The Android emulator used software CPU emulation. Absolute times do not predict
phone performance. The JVM batches ran in a fixed order with broad dispersion.
The lower counter median is inconclusive. The stack option raised time and
allocations on both runtimes. Native timing, allocations and symbol quality need
a separate Apple device run. The parser recognizes JVM-style frames and may
report `unavailable` elsewhere.

Keep this experiment outside the public API. A wrapped call can still be counted
when IR, R8, ProGuard or the Native compiler folds the getter or inlines its caller.
A removed branch cannot emit a sample, and optimized or obfuscated stacks may lose
callers. Missing samples cannot establish that a flag is unused. Prefer a local
counter for a specific QA question and turn on stack capture only for a short run.
