# Runtime measurements · 22 December 2026

These are measurements of **published 2.0.0-alpha01** on one host. The three fixes under
review are outside this baseline. [Reproduction steps](../../README.md) ·
[JVM replay](replay.csv) · [JVM](jvm.csv) · [Android](android.csv) · [Distributions](runtime-summary.csv)

At **50 flags**, a repeated remote Int read took **24.4 ns** on the JVM and **50.7 ns** on
the Android emulator. A raw string map lookup plus parsing took 10.5 and 20.0 ns.
Capturing a snapshot stayed near 40 allocated bytes across sizes. Publishing a copied map
and notifying a growing number of subscribers showed the largest increases with size.
These results support measuring publication frequency and actual subscriber counts in an
app before considering a cache or changing snapshot semantics.

## Replaying the original input

The original Kotlin source and scripts ran in a separate directory. Temurin 21.0.5,
compiler 2.4.21, JVM target 17, stdlib 2.3.0 and coroutines 1.11.0 were used. The SHA-256 of
`featured-core-jvm-2.0.0-alpha01.jar` was
`9164a9a44e45c53616db5d7cdedcb297c97c1144efa1df00c170480105f19319`.
Each of three fresh JVMs used a fixed 256 MiB heap, `-Xbatch` and `-XX:-TieredCompilation`.
Two extra 100-key passes preceded seeded size permutations. Each operation had five
warmups and seven timed batches per size and fork. All 504 checksums matched.

Each cell gives the supplied time → replay time in ns/op, then median B/op.
All 24 allocation medians matched. Host and runtime differences preclude interpreting
the absolute time difference as a change in Featured.

| Operation | 10 | 50 | 100 | 1,000 |
|---|---:|---:|---:|---:|
| Local Int | 14.8 → 7.3 / 48 | 29.8 → 7.4 / 48 | 53.5 → 7.6 / 48 | 30.5 → 7.6 / 48 |
| Remote Int | 70.2 → 15.2 / 64 | 85.1 → 17.0 / 64 | 60.3 → 16.9 / 64 | 57.3 → 19.7 / 64 |
| Snapshot Int | 55.6 → 25.4 / 40 | 47.7 → 34.9 / 40 | 83.7 → 35.6 / 40 | 61.9 → 18.9 / 40 |
| Capture snapshot | 35.7 → 11.1 / 40 | 18.4 → 10.4 / 40 | 36.7 → 10.7 / 40 | 35.8 → 10.8 / 40 |
| Create and close | 38.9 → 24.3 / 184 | 71.5 → 19.4 / 160 | 74.7 → 19.7 / 160 | 49.1 → 23.1 / 184 |
| Copy active map | 402.3 → 78.6 / 560 | 1,496.9 → 369.7 / 2,608 | 3,435.1 → 768.7 / 5,120 | 26,925.7 → 9,990.8 / 48,288 |

The diagnostic printed by all three processes showed `DEFAULT 0` for both sessions and
`ERROR` versus `MISSING` for the same key after a peer published an empty version.

## Generated consumer

The host was an Apple M3 Max, 14 CPU cores, 36 GiB RAM, macOS 27.0.1 arm64, on AC power.
Gradle 9.4.1, AGP 9.2.1, Kotlin 2.4.21 and coroutines 1.11.0 built the two workloads.
JVM runs used JBR 17.0.9, a 256 MiB heap, `-Xbatch -XX:-TieredCompilation -XX:CompileThreshold=1500`.
The Android target was a Pixel 9 **emulator**, API 36 arm64, build BE2A.250530.026.F3,
4 KiB pages, release + R8, ART `speed`. Physical device measurements remain open.

The runner created five fresh processes for each platform and size. Per process there were
eight warmup batches and seven measured batches per repeated operation. The table shows
median and p90 of 35 batch means in nanoseconds and estimated allocated bytes per operation.
The measurements include the loop and checksum. A raw Int array, a string map, a map copy
and direct StateFlow delivery provide in-process comparisons. They do less work than the
resolver, which handles precedence, diagnostics and fallback. R8 and JIT optimizations can
affect constant reads. The replay uses different parameter construction, JVM and warmup.

| 50 flags | JVM median / p90 ns | JVM B | Android median / p90 ns | Android B |
|---|---:|---:|---:|---:|
| Raw Int array | 0.74 / 0.79 | 0 | 0.91 / 1.07 | 0 |
| String map → Int | 10.54 / 11.19 | 0 | 20.02 / 21.67 | 0 |
| Create, close outside timing | 15.06 / 60.84 | 184 | 41.52 / 54.14 | 176 |
| Create and close | 16.27 / 20.38 | 168 | 72.12 / 156.69 | 179 |
| Local Int | 8.28 / 9.16 | 48 | 20.06 / 22.23 | 49 |
| Forced Boolean | 4.66 / 7.37 | 48 | 18.78 / 20.92 | 48 |
| Missing remote | 20.07 / 26.22 | 48 | 27.23 / 29.64 | 56 |
| Invalid remote Int | 39.99 / 43.54 | 48 | 60.57 / 64.90 | 50 |
| Remote Int, rotating keys | 24.42 / 28.79 | 64 | 50.66 / 52.39 | 65 |
| Generated Int getter | 36.08 / 58.07 | 64 | 50.51 / 55.82 | 65 |
| Inspect value and source | 17.09 / 41.26 | 64 | 50.21 / 52.98 | 65 |
| Remote Boolean | 25.54 / 27.62 | 48 | 30.97 / 34.63 | 49 |
| Remote String | 20.21 / 23.54 | 48 | 30.10 / 33.65 | 49 |
| Remote Long | 28.73 / 31.89 | 72 | 68.36 / 72.49 | 66 |
| Remote Double | 28.99 / 31.93 | 128 | 90.22 / 99.13 | 115 |
| Capture snapshot | 7.41 / 8.09 | 40 | 14.18 / 39.38 | 40 |
| Snapshot Int | 19.86 / 20.44 | 40 | 40.93 / 44.18 | 41 |
| Group snapshot | 11.72 / 12.06 | 104 | 33.23 / 58.32 | 97 |
| Group Int | 33.57 / 33.86 | 40 | 39.33 / 43.42 | 41 |
| Raw map copy | 374 / 399 | 2,584 | 1,239 / 1,326 | 2,254 |
| Copy active map | 329 / 343 | 2,600 | 1,229 / 1,287 | 2,254 |
| Copy and publish | 335 / 350 | 2,600 | 1,298 / 1,351 | 2,270 |
| Read override | 34.33 / 40.94 | 64 | 37.84 / 42.74 | 65 |
| Set + reset in memory | 325 / 402 | 1,112 | 908 / 1,403 | 1,114 |
| Observe first + cancel | 5,556 / 5,932 | 7,840 | 33,212 / 34,228 | 7,733 |
| StateFlow → 1 | 216 / 239 | 108 | 544 / 714 | 112 |
| Observe → 1 | 671 / 2,026 | 778 | 1,573 / 2,634 | 693 |
| StateFlow → 50 | 3,278 / 3,880 | 4,049 | 8,222 / 19,285 | 3,979 |
| Observe → 50 | 25,403 / 193,950 | 36,586 | 63,026 / 66,441 | 31,364 |
| Update last field of one group | 6,231 / 7,195 | 5,188 | 5,220 / 17,024 | 5,266 |

For observer delivery, every collector on the same event loop must acknowledge each
alternating value. One operation includes publication to **all** N collectors of a
single key and the barrier. Both versions use prebuilt maps. Changing the last group
field exercises the full equality check. These timings exclude UI rendering, disk I/O,
Firebase parsing and network latency. The high JVM p90 for 50 subscribers warrants
repeating the experiment under an app workload before setting a performance gate.

## Scaling and memory

Cells are JVM / Android medians. First access is measured once per process after creating
the in-memory provider, entering the coroutine runner and warming the clock. It includes
class and group initialization. End-to-end app launch is a separate measurement.

| Metric | 10 | 50 | 100 | 1,000 |
|---|---:|---:|---:|---:|
| First create, µs | 2,999 / 46 | 2,967 / 45 | 2,970 / 43 | 3,696 / 40 |
| First getter, µs | 12,972 / 87 | 13,448 / 129 | 13,471 / 149 | 21,700 / 847 |
| Repeated create, ns | 12.9 / 40.4 | 15.1 / 41.5 | 15.1 / 41.2 | 13.8 / 44.2 |
| Remote Int, ns | 20.4 / 50.1 | 24.4 / 50.7 | 23.1 / 50.8 | 25.9 / 52.2 |
| Snapshot, ns | 7.3 / 14.4 | 7.4 / 14.2 | 7.4 / 14.0 | 7.4 / 15.2 |
| Snapshot Int, ns | 15.2 / 38.8 | 19.9 / 40.9 | 18.5 / 39.0 | 21.0 / 40.1 |
| Copy + publish, µs | 0.08 / 0.32 | 0.34 / 1.30 | 0.75 / 2.48 | 10.62 / 24.52 |
| Notify N collectors, µs | 4.1 / 12.1 | 25.4 / 63.0 | 54.0 / 129.7 | 545.6 / 1,300.0 |
| Last group field, µs | 1.0 / 1.9 | 6.2 / 5.2 | 10.4 / 8.9 | 79.7 / 81.8 |
| Retained per active copy, B | 556 / 476 | 2,644 / 2,204 | 5,153 / 4,317 | 48,495 / 40,305 |
| Open heap change, KiB | 141 / 8 | 143 / 8 | 145 / 12 | 187 / 64 |
| Android process PSS, KiB | 5,728 | 5,799 | 5,763 | 6,460 |

JVM allocations count the runner thread. Android uses the [ART process counter](https://developer.android.com/reference/android/os/Debug#getRuntimeStat(java.lang.String)),
which can update in batches and include background work. First-call Android allocations
are omitted. The heap deltas use a GC request and `totalMemory - freeMemory`. Opening
includes the first read, class loading and benchmark overhead. Retained bytes use
`100,000 / N` live copies with shared strings and include list references. PSS covers
the entire process. None of these measurements isolates an exact per-session heap size.

## Checking the cost of the recovery fix

A separate experiment paired the published core with the development core containing
[#373](https://github.com/androidbroadcast/Featured/issues/373) at 50 flags. It used the
same nominal artifact version in an isolated Maven directory. The candidate JVM JAR's
SHA-256 was `59282b88230d49c61e5b62ca96c4a2ba86de6e0532aefa1bb1493fc494711536`.
The generated consumer and all other JVM classpath JARs had matching entry checksums.
The benchmark does not include Firebase.

Six fresh process pairs per platform alternated which core ran first. All sample counts
and checksums matched. These are measurements of normal, successfully initialized
sessions. Each process contributes the median of its seven batches. Cells show published
→ candidate medians in ns/op, then median **within-pair** change. Differences can have
a different sign from the difference between medians. Keep this time window separate
from the five-fork experiment above.

| 50 flags | JVM | Android emulator |
|---|---:|---:|
| Local Int | 8.90 → 8.42 (−0.05) | 24.72 → 23.15 (+0.41) |
| Remote Int | 25.41 → 25.45 (−0.25) | 56.51 → 56.44 (−1.41) |
| Missing remote | 20.19 → 26.55 (+5.73) | 29.93 → 31.60 (+1.95) |
| Generated getter | 38.06 → 39.59 (+1.66) | 54.47 → 54.54 (+0.17) |
| Inspect | 18.28 → 18.63 (+0.41) | 56.21 → 58.88 (+2.78) |
| Snapshot | 7.41 → 7.71 (+0.29) | 15.38 → 15.84 (+1.33) |
| Group snapshot | 11.89 → 8.76 (−3.26) | 33.37 → 33.77 (+0.21) |
| Override read | 35.11 → 20.85 (−14.23) | 43.40 → 43.16 (−0.20) |

The JVM missing-key and generated getter deltas were positive in all six pairs
(+2.89 to +12.71 ns and +1.02 to +3.21 ns). Remote Int stayed within −1.11 to
+0.36 ns. JVM allocations for those three reads stayed at 48, 64 and 64 B/op.
Android samples for each of those deltas crossed zero. The opposite JVM movements
for group snapshots and overrides make it unsafe to generalize this JIT result to
other code shapes. There is no demonstrated app-level bottleneck to justify a
production optimization here.

Raw pairs and ranges are available for [JVM](paired/jvm.csv),
[JVM candidate](paired/jvm-candidate.csv), [JVM differences](paired/jvm-deltas.csv),
[Android](paired/android.csv), [Android candidate](paired/android-candidate.csv)
and [Android differences](paired/android-deltas.csv).
