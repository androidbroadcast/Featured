# Published 2.0.0-alpha04 build baseline

[Fixture and commands](../../builds.md#matched-release-check) · [252 builds](alpha04.csv) · [Summary](alpha04-summary.csv) · [Bytecode and R8 controls](alpha04-proof.csv)

The 30 December run used the published plugins and libraries from Maven Central.
The graph contains 49 Kotlin/JVM libraries and one minified Android app, 50 keys,
diamond dependencies and AndroidX Activity 1.13.0. The handwritten app keeps
the same modules and Android dependencies. Only the two Featured modes apply
the plugins and consume Featured artifacts.

The host was Linux x86_64 on AMD EPYC 9V74, limited to four CPUs and 16 GiB.
The build used Temurin 17.0.21.1, Gradle 9.4.1, AGP 9.2.1, Kotlin 2.4.21,
compile SDK 37, target SDK 36 and min SDK 24. The wrapper ran offline with
four workers, parallel execution, in-process compilation and a 4 GiB daemon heap.
We ran no other Gradle builds during the series.

## Timing

Each block starts a fresh project and daemon for each mode and rotates their order.
Each project runs all seven cases with two warmups and four recorded builds per
case. The nine preparation builds and 126 warmups are excluded. No daemon restarted
during a timed iteration. CC means Gradle's configuration cache. Only the restore
case uses the task output cache. Percentages compare medians. The summary also
includes within-round changes, which can differ even in sign.

Each cell gives a median in seconds (minimum–maximum), n = 12.

| Case | Plain | IR off | IR on | Off vs plain | On vs plain | On vs off |
|---|---:|---:|---:|---:|---:|---:|
| Clean release | 46.33 (32.71–59.93) | 48.04 (39.07–72.34) | 47.61 (41.01–57.23) | +3.7% | +2.8% | -0.9% |
| No change | 4.30 (3.11–7.17) | 5.23 (2.92–10.58) | 4.63 (2.41–5.85) | +21.6% | +7.7% | -11.4% |
| No change, CC off | 9.44 (7.90–11.33) | 9.13 (6.89–12.26) | 9.05 (6.49–14.13) | -3.3% | -4.2% | -0.9% |
| Restore after clean | 6.10 (3.84–10.11) | 6.23 (4.39–8.83) | 6.64 (4.70–10.72) | +2.0% | +8.7% | +6.6% |
| Private body | 18.31 (11.79–26.14) | 17.76 (11.34–35.71) | 15.62 (8.24–27.17) | -3.0% | -14.7% | -12.0% |
| Public ABI | 15.77 (10.99–27.50) | 17.96 (11.46–20.65) | 13.10 (9.50–16.32) | +13.9% | -16.9% | -27.1% |
| Rename key | 14.62 (8.14–20.65) | 21.80 (16.18–33.07) | 22.80 (16.76–29.82) | +49.1% | +56.0% | +4.6% |

| Block deltas in running order | Off vs plain | On vs plain | On vs off |
|---|---|---|---|
| Clean release | -3.5%, +3.5%, +28.2% | -10.0%, -5.2%, +17.1% | -6.7%, -8.4%, -8.6% |
| No change | +33.2%, +61.3%, -25.3% | +17.8%, +0.1%, -11.9% | -11.6%, -37.9%, +18.0% |
| No change, CC off | +6.4%, -2.4%, -17.5% | +0.7%, +9.5%, -17.0% | -5.3%, +12.2%, +0.6% |
| Restore after clean | -11.2%, +15.8%, -6.3% | +19.2%, -15.4%, +17.8% | +34.2%, -27.0%, +25.7% |
| Private body | +0.6%, +40.9%, +5.8% | -15.9%, +13.1%, -9.6% | -16.3%, -19.7%, -14.6% |
| Public ABI | -36.1%, +35.4%, +16.9% | -43.4%, -7.4%, -18.7% | -11.4%, -31.6%, -30.4% |
| Rename key | +32.3%, +79.0%, +31.4% | +27.7%, +52.3%, +68.4% | -3.5%, -14.9%, +28.2% |

The pooled medians hide variation between daemon lifetimes. For example, the
change in ABI cost without IR switches sign across blocks. A key rename costs
more in all three blocks for both Featured modes. It changes a Kotlin build
script, invalidates the configuration cache and reaches nine compiler tasks.
The handwritten lookup changes only the body of a function in feature0.

## Cache and invalidation checks

All 252 logs were checked against the task graph. Each row below holds for
all 12 observations of the relevant modes. A compile count is the number of
Kotlin compiler tasks executed. R8 ran for all edits and clean builds.

| Case | Kotlin tasks, plain / Featured | Generators run | Index | Key check | Configuration |
|---|---:|---:|---|---|---|
| Clean | 50 / 50 | 50 | Ran | Ran | Reused |
| No change | 0 / 0 | 0 | Up to date | Up to date | Reused |
| No change, CC off | 0 / 0 | 0 | Up to date | Up to date | Off |
| Restore after clean | 0 / 0 | 0 | From cache | From cache | Reused |
| Private body | 1 / 1 | 0 | Ran | Up to date | Reused |
| Public ABI | 9 / 9 | 0 | Ran | Up to date | Reused |
| Rename key | 1 / 9 | 1 | Ran | Ran | Reused in plain, stored in Featured |

All 50 Kotlin compilations and R8 restored from cache. Featured also restored
50 generators, the index, key verification and application policy. Across the
entire task graph Gradle reported 70 restored tasks in plain and 123 in each
Featured mode. The edit checks inspect the changed library bytecode and the
normalized key report. Repeating a path to one producer is valid.

## Classpath and JVM diagnostics

The [six scans per mode](alpha04-scan.csv) counted 3,854 class files across 79
classpath entries (3,621 external classes, 15,024,490 uncompressed class bytes
in total). With IR off and on respectively, the median index action took 178
and 141 ms. The key check itself took 4 and 6 ms. These are measurements of
the two actions on prepared inputs. They exclude Kotlin compilation and R8.

[Adding AppCompat 1.8.0 and Material 1.14.0](alpha04-large-scan.csv)
raised the totals to 105 entries, 6,717 classes, 6,484 external classes and
26,861,305 uncompressed class bytes. The two median index actions took 256
and 264 ms. Checking the resulting keys took 6 and 3 ms. In both graphs the
scan was much smaller than the observed change in median build time after a
DSL edit. This does not establish a bound for a different dependency graph.

A separate instrumented diagnostic switched between three plugin classpaths
on **one** daemon, first preparing the builds, then scanning and profiling
edits. This produced [anomalously slow R8 work](alpha04-mixed-rename.csv)
even in the handwritten app. Its median R8 task alone took 71.31 seconds.
After the first measured IR edit, [HotSpot's code cache](alpha04-mixed-jit.txt)
had filled three times, with only 14 KiB free for non-profiled methods.
`jcmd <pid> Compiler.codecache` reported that JIT compilation was disabled.
This was a shared-daemon stress case. It does not isolate a cost of Featured.
Keep these observations separate from the release timing series. The
[diagnostic runner](../../diagnose.py) now stops the preparation daemon and
uses a fresh process for each mode's rename profile. The main timing series
already used that isolation for all 252 builds.

### Repeat with isolated processes

After two warmups per project, [three profiled edits](alpha04-rename.csv)
per mode ran with [JIT still enabled](alpha04-rename-jit.txt) and zero code
cache stops in all three processes. Reproduce this control with
`python3 -B benchmarks/diagnose.py --offline --version 2.0.0-alpha04 --sizes 50 --scans 0 --profiles 0 --edits 3 --out "$work/edits"`
after caching the published artifacts.

| Mode | Median total, s | Configuration, s | Kotlin tasks | Kotlin sum, s | R8, s | Index task, ms | Key check, ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| Plain | 26.67 | Reused | 1 | 2.08 | 19.79 | — | — |
| IR off | 35.99 | 3.99 | 9 | 4.36 | 16.92 | 223 | 15 |
| IR on | 31.40 | 2.79 | 9 | 2.62 | 17.29 | 154 | 8 |

A DSL edit reconfigured the project in every run. Compilation task times
overlap. The Gradle profile includes instrumentation, and separate column
medians cannot be added to reconstruct a build. The index and key tasks
cost much less than reconfiguration in this control. Neither diagnostic
series contributes to the wall-time budget.

## Fresh process memory

The [nine diagnostic clean builds](alpha04-profile.csv) each started a new
single-use daemon. Both Gradle caches were disabled. Kotlin ran in process.
RSS is the median sampled peak (minimum–maximum) across three processes.
It excludes the wrapper, child processes and the OS page cache outside
the process. Polling can miss a short-lived peak. The time columns are
medians from Gradle's profiler with a cold process. Compare them only
within this diagnostic, separately from the warmed builds above.

| Mode | Peak daemon RSS, MiB | Total, s | R8, s | Index task, ms | Key check, ms |
|---|---:|---:|---:|---:|---:|
| plain | 2851 (2720–2950) | 185.96 | 49.61 | — | — |
| no-ir | 2522 (2455–2572) | 194.63 | 58.50 | 457 | 19 |
| ir | 2526 (2442–2870) | 209.57 | 69.87 | 616 | 14 |

With three observations per mode these peaks do not establish a memory
saving from enabling either plugin. The IR range overlaps the control.

## Binary controls

The [independent proof run](alpha04-proof.csv) used the same 50-key generator.
The direct fixed-off call survived in bytecode with IR disabled and disappeared
with IR enabled. Every final DEX passed the [shared reader](../../../scripts/android_dex.py).
Both Featured releases retained the remote, fallback and always-on controls and
removed the guarded marker. Switching the force on and introducing an unguarded
call each restored that marker. Reverting the edits removed it again. The APKs
were 123,697 bytes in both Featured modes, with 190,972 bytes of uncompressed
DEX. Plain used 117,997 and 178,036 bytes respectively.
