# Gradle, Kotlin IR and R8 · 22 December 2026

[Reproduction and fixture design](../../builds.md) · [Runtime measurements](runtime.md)

The fixture uses 49 Kotlin/JVM libraries and an Android app, a diamond of API dependencies
and AndroidX Activity 1.13.0. All measurements use published 2.0.0-alpha01, Gradle 9.4.1,
Kotlin 2.4.21, AGP 9.2.1, JBR 17.0.9, compile SDK 37 and target SDK 36. The host was an
Apple M3 Max, 14 CPU cores, 36 GiB RAM, macOS 27.0.1 arm64, on AC power.

## Comparing 50 flags on separate Gradle daemons

This comparison isolates each consumer from previous projects with different
buildscript classpaths. Each case runs three blocks. A block runs the three
projects in sequence, each with a fresh daemon, four warmup builds and four
measured builds. The order rotates, giving each project one turn in each
position. The wrapper runs offline with four workers, a 4 GiB heap and the
Kotlin compiler in process. Release builds include shrinking whenever inputs
require it. The task output cache is enabled only for the restore case.

The table gives median elapsed seconds (min–max). CC means configuration cache.
The 12 builds in each cell are clustered in three daemon lifetimes.
The [252 measurements](isolated.csv) and [summary](isolated-summary.csv) exclude
252 warmups. All 63 daemon starts across the cases occurred on the first warmup
of a batch. Preparation used a separate daemon.

| 50 flags | Plain | Featured, no IR | Featured, IR |
|---|---:|---:|---:|
| Clean | 4.15 (3.87–4.66) | 4.91 (4.46–5.27) | 4.83 (4.61–5.28) |
| No changes, CC reused | 0.68 (0.64–0.71) | 0.67 (0.63–0.70) | 0.65 (0.64–0.70) |
| No changes, CC disabled | 1.12 (1.07–1.17) | 1.19 (1.13–1.23) | 1.17 (1.09–1.30) |
| Clean and restore | 1.17 (1.13–1.21) | 1.30 (1.25–1.35) | 1.30 (1.28–1.36) |
| Private body | 2.30 (2.04–2.69) | 2.40 (2.22–2.71) | 2.32 (2.10–2.51) |
| Public ABI | 2.28 (2.05–2.58) | 2.56 (2.21–3.12) | 2.39 (2.24–2.74) |
| Key rename | 2.20 (2.04–2.57) | 3.27 (2.98–3.77) | 3.27 (2.98–3.61) |

With IR the clean build added 685 ms over plain by the difference of medians.
The clean build difference was positive in every block (+570, +709 and +719 ms
using each block's medians). The corresponding changes from turning on IR
alone were +29, −91 and −239 ms. The two comparisons answer different questions.
The first includes source generation, verification, dependencies, Kotlin and R8.

The largest median difference in the isolated series was a key edit (+1.07 s
with IR). All three blocks showed the same direction (+1.06, +0.99 and +1.14 s).
The DSL change invalidated configuration, regenerated one library and ran nine
Kotlin compilation tasks. Editing the raw key in handwritten code retained
configuration and ran one compiler task. The difference measures those two
workflows together. It cannot be attributed to key verification alone.

## Iterating on a shared daemon

For each case, the [50-flag series](steady50.csv) runs two warmups and six measured builds
of each mode consecutively. A fresh daemon starts before each case. Each mode gets
the same number of warmups. The first mode rotates between cases. The Gradle settings
match the separate daemon series. This schedule was also used for the size comparison.

| 50 flags | Plain | Featured, no IR | Featured, IR |
|---|---:|---:|---:|
| Clean | 4.66 (4.09–5.18) | 5.78 (5.36–7.25) | 5.50 (5.24–5.65) |
| No changes, CC reused | 0.58 (0.55–0.61) | 0.62 (0.60–0.67) | 0.62 (0.56–0.71) |
| No changes, CC disabled | 1.10 (1.03–1.15) | 1.12 (1.09–1.19) | 1.24 (1.14–1.40) |
| Clean and restore | 1.16 (1.14–1.33) | 1.33 (1.30–1.36) | 1.29 (1.25–1.36) |
| Private body | 2.42 (2.35–2.53) | 2.27 (2.05–2.92) | 1.76 (1.71–1.80) |
| Public ABI | 2.47 (2.44–2.55) | 3.38 (3.11–7.98) | 2.49 (2.29–2.80) |
| Key rename | 2.45 (2.22–2.73) | 4.30 (4.06–9.50) | 3.19 (3.08–5.47) |

With IR, the clean build took 0.84 s longer than the plain median. Reusing the
configuration cache saved about 0.63 s on an unchanged build. Restoring task outputs
cut the clean median from 5.50 to 1.29 s. Body and ABI results are sensitive to
which caches and classes are already warm. A negative time difference does not
establish that a plugin speeds up the build.

## Flag count

The [other sizes](scale.csv) use three measured runs per cell after two warmups.
There are [315 observations on warm projects](steady-summary.csv) across the four
sizes. Each cell gives median seconds in order **plain / no IR / IR**. The project
graph stays fixed, so the 10-flag case still configures and compiles 50 modules.

| Case | 10 | 50 | 100 | 1,000 |
|---|---:|---:|---:|---:|
| Clean | 4.40 / 6.01 / 12.69 | 4.66 / 5.78 / 5.50 | 4.88 / 6.28 / 5.51 | 5.12 / 7.30 / 7.07 |
| No changes, CC reused | 0.78 / 0.89 / 0.77 | 0.58 / 0.62 / 0.62 | 0.64 / 0.70 / 0.64 | 0.67 / 0.69 / 0.67 |
| No changes, CC disabled | 1.15 / 1.12 / 1.46 | 1.10 / 1.12 / 1.24 | 1.11 / 1.14 / 1.34 | 1.14 / 1.18 / 1.34 |
| Clean and restore | 1.53 / 1.31 / 1.32 | 1.16 / 1.33 / 1.29 | 1.22 / 1.31 / 1.29 | 1.22 / 1.35 / 1.33 |
| Private body | 2.63 / 2.57 / 3.51 | 2.42 / 2.27 / 1.76 | 2.56 / 2.75 / 2.21 | 2.83 / 3.31 / 2.56 |
| Public ABI | 2.47 / 2.92 / 2.77 | 2.47 / 3.38 / 2.49 | 2.31 / 3.19 / 2.62 | 2.58 / 3.57 / 3.51 |
| Key rename | 2.43 / 3.79 / 3.48 | 2.45 / 4.30 / 3.19 | 2.44 / 3.67 / 3.12 | 2.61 / 4.58 / 3.53 |

### Repeating clean builds in reverse size order

The original 10-flag IR measurements took 12.60–15.59 s. To check this result,
the [repeat](reverse.csv) ran in order 1,000, 100, 50 and 10 flags, with two
warmups and six measured builds per mode at each size. The table gives median
seconds (min–max). [Summary of all 72 builds](reverse-summary.csv).

| Flags | Plain | Featured, no IR | Featured, IR |
|---:|---:|---:|---:|
| 10 | 4.12 (3.72–4.64) | 4.80 (4.60–5.93) | 4.46 (4.37–4.84) |
| 50 | 4.51 (4.13–5.14) | 5.72 (5.52–6.42) | 5.71 (5.58–6.20) |
| 100 | 4.66 (3.97–4.90) | 6.00 (5.87–6.50) | 6.07 (6.00–6.19) |
| 1,000 | 4.84 (4.74–5.58) | 7.82 (7.53–8.47) | 7.63 (7.40–8.02) |

The slowdown at 10 flags did not repeat. Task counts and cache outcomes were the
same, and each variant's APK and DEX sizes matched the first run. The data do not
isolate a cause for the original delay. Both series are retained separately.
At 50 flags the IR build took 1.20 s longer than plain in this repeat.

## Cost of enabling IR

The [84-build comparison](ir-pair.csv) alternated the order of the two Featured
projects, keeping the Gradle plugin classpath the same. In each of six measured
pairs, subtract the run without IR from the run with IR. The median of these
paired differences is a separate statistic from subtracting the mode medians.
[Summary by mode](ir-pair-summary.csv).

| 50 flags | No IR, median ms | IR, median ms | Paired change in ms, median (min to max) |
|---|---:|---:|---:|
| Clean | 4,800 | 4,865 | +200.0 (−159.9 to +403.7) |
| No changes, CC reused | 638 | 628 | −4.4 (−32.1 to +13.7) |
| No changes, CC disabled | 1,132 | 1,137 | −2.6 (−63.0 to +39.7) |
| Clean and restore | 1,275 | 1,273 | −8.4 (−53.6 to +24.6) |
| Private body | 2,272 | 2,272 | −10.8 (−41.8 to +66.2) |
| Public ABI | 2,198 | 2,250 | −12.0 (−94.7 to +125.3) |
| Key rename | 2,935 | 2,918 | −12.8 (−106.9 to +78.6) |

Every paired range crosses zero. Enabling IR clearly changed the artifact, but these
measurements do not establish a consistent wall-time penalty or speedup. The fixture
measures the cost of enabling the plugin across the build, including downstream
changes to bytecode and R8 work. It does not time the compiler visitor in isolation.

## What survives in the artifact

The [artifact results](proof.csv) come from independent fresh projects. Every cell is
signed APK bytes / uncompressed DEX bytes. The last column gives the DEX difference
from switching on IR with all declarations unchanged.

| Flags | Plain | Featured, no IR | Featured, IR | IR change, B |
|---:|---:|---:|---:|---:|
| 10 | 117,441 / 175,356 | 122,089 / 184,828 | 122,045 / 184,712 | −116 |
| 50 | 117,997 / 178,036 | 123,645 / 190,840 | 123,609 / 190,672 | −168 |
| 100 | 118,701 / 181,100 | 124,933 / 195,632 | 124,881 / 195,492 | −140 |
| 1,000 | 129,325 / 238,892 | 147,393 / 282,084 | 147,377 / 281,944 | −140 |

At 50 flags the IR build added 5,612 APK bytes and 12,636 DEX bytes over the handwritten
app. Before shrinking, the app and project libraries contained 51 classes / 67,566 bytes
for plain, 240 / 410,041 without IR and 240 / 409,955 with IR. The caller itself shrank
from 5,916 to 5,830 bytes. This fixture has two forced getter calls and a deliberately
small implementation behind the false gate. The savings depend on the code reachable
only through that branch.

The [instruction excerpts](gates-50.txt) show that the forced-off caller loses both
the getter and the call to `guardedPath()` before R8. Its private method and literal
still exist at that point. After R8, the guarded string is absent from every DEX in
the IR build. It remains without IR. The dynamic and DefaultOnly getters survive, as
do their DEX markers and the always-on control. This held at all four sizes.

Changing the release force to true restored the guarded marker. Adding an unguarded
call made the removal assertion fail as intended. Reverting the edit restored the
original result. Negative input checks also rejected a missing APK, an empty archive
and missing caller bytecode. This demonstrates elimination for this Kotlin caller and
its final Android artifact. It cannot prove source exclusion across all KMP targets.

## Executing the minified APKs

The [160 cold starts](device.csv) ran on a Pixel 9 emulator, API 36 arm64, ART `speed`.
All scores and branch markers matched. With 50 flags, every variant returned 2,128.
The dynamic branch tracked the input. The forced-off branch never ran with either
input, including in the no-IR APK that still contained the code. Forcing it on or
calling it unconditionally produced the marker on both inputs at all sizes.

Each cell gives the median Android `am start -W` total time in ms (min–max), followed
by median process PSS in KiB from `dumpsys meminfo`. Each main APK ran 12 times
per size, with a cold process and a warmed OS page cache. The two control APKs ran
twice per size and are excluded from the timing table.

| Flags | Plain | Featured, no IR | Featured, IR |
|---:|---:|---:|---:|
| 10 | 107 (93–124) / 17,853.5 | 111.5 (97–168) / 17,918 | 111.5 (87–142) / 17,888.5 |
| 50 | 106 (89–124) / 17,871 | 111.5 (100–142) / 17,963.5 | 104 (91–124) / 17,931.5 |
| 100 | 106.5 (88–114) / 17,855.5 | 99.5 (83–136) / 17,938.5 | 104.5 (91–133) / 17,935 |
| 1,000 | 108.5 (84–129) / 18,077.5 | 103 (93–133) / 18,255.5 | 106 (91–141) / 18,241.5 |

Launch times overlap substantially. These runs cannot establish a startup improvement
or regression. PSS includes the entire process and shared pages. At 50 flags the
median IR process used about 61 KiB more than the baseline in this fixture.

## Alternating projects

The [126 measurements](rotating.csv) cover seven cases, three modes and six recorded
rounds after two warmup rounds. [Summary with per-round differences](rotating-summary.csv).
Each case used its own Gradle daemon and private registry. There were no daemon restarts
inside measured rounds. Switching between different projects and plugin classpaths
on the same daemon can add work. This experiment measures that workload.

The table gives median elapsed seconds (min–max), including wrapper startup.

| 50 flags | Plain | Featured, no IR | Featured, IR |
|---|---:|---:|---:|
| Clean | 44.13 (21.49–45.47) | 55.88 (53.50–57.89) | 53.64 (15.77–57.04) |
| No changes, CC reused | 1.15 (0.96–2.10) | 1.03 (0.83–1.87) | 1.03 (0.86–1.57) |
| No changes, CC disabled | 3.17 (2.10–5.27) | 2.63 (1.25–4.42) | 1.85 (1.08–3.50) |
| Clean and restore | 1.61 (1.56–2.02) | 1.79 (1.33–2.17) | 1.35 (1.22–1.83) |
| Private body | 10.23 (7.71–23.83) | 9.33 (5.58–25.21) | 7.81 (4.58–10.27) |
| Public ABI | 20.29 (15.37–57.77) | 17.35 (4.28–19.29) | 16.02 (4.86–39.37) |
| Key rename | 16.29 (8.10–16.81) | 14.27 (6.62–20.50) | 13.39 (6.15–20.49) |

Task outcomes were reproducible even when elapsed times varied. CC means configuration
cache. The build cache was disabled except for the restore case. Each project used its
own local task cache. The runner validated each report's key count and every key rename.

| Input change | Kotlin compile tasks run | Featured generators run | VerifyKeys | R8 |
|---|---:|---:|---|---|
| Clean | 50 | 50 | Executed | Executed |
| No changes, CC on or off | 0 | 0 | UP-TO-DATE | UP-TO-DATE |
| Clean and restore | 0 | 0 | FROM-CACHE | FROM-CACHE |
| Private body | 1 | 0 | UP-TO-DATE | Executed |
| Public ABI | 9 | 0 | Executed | Executed |
| DSL key rename | 9 | 1 | Executed | Executed |

The handwritten baseline used the same number of Kotlin compile tasks except on a key
edit, where a single Kotlin file changed. Its configuration cache remained valid. Gradle
explicitly attributed the Featured cache miss to the altered library build script.
Restores recovered 121 tasks in each Featured mode and 70 in plain. DEX and signed APK
sizes matched the artifact experiment in every clean, unchanged and restored build.

## Key verification and classpath traversal

The [48 scans](scan.csv) used prepared inputs, two warmups and six measured
executions per size and mode. Configuration and build caches were off. Only
`:app:verifyFeaturedKeysRelease` was forced to run. The timer started after
the diagnostic hook recorded the resolved paths. It covered archive traversal,
reading class annotations with ASM, duplicate detection and writing the sorted
report. Each report contained exactly the expected number of keys. The task
column includes the surrounding Gradle work and diagnostic hooks.

Both modes visited 79 classpath entries, including 49 project libraries. The
external dependencies account for 3,607 classes at every size. Times below are
median milliseconds with the action range in parentheses. Class bytes are
uncompressed. The task column lists **no IR / IR**.

| Flags | Classes | Class bytes | Action, no IR | Action, IR | Task |
|---:|---:|---:|---:|---:|---:|
| 10 | 3,680 | 14,685,398 | 64.2 (58.1–69.9) | 63.9 (58.0–68.2) | 72.5 / 72.0 |
| 50 | 3,840 | 14,985,026 | 62.9 (61.8–80.2) | 63.2 (61.8–78.0) | 72.5 / 77.0 |
| 100 | 3,852 | 15,035,943 | 72.1 (64.4–130.5) | 66.4 (64.4–76.1) | 79.5 / 75.0 |
| 1,000 | 3,852 | 15,538,178 | 65.4 (60.7–71.2) | 69.7 (62.0–78.0) | 74.0 / 78.0 |

Increasing the number of declarations inside existing groups adds class bytes
without necessarily adding classes. At 50 flags, over 93% of the classes came
from external dependencies. On this graph the scan takes tens of milliseconds
when forced, while the affected release builds take seconds. The task can also
stay up to date or be restored. These separate measurements give no evidence
that a per-artifact index would materially improve this workload. They do not
isolate ZIP I/O from parsing or predict the cost on a larger external classpath.

## Separate clean build profiles

The [nine diagnostic profiles](profile.csv) use single-use daemons, both caches off,
`--profile --info` and 2,210 RSS samples in total. The table gives medians over three
builds per mode. RSS is the highest observed resident set of the Gradle process in
each build, reported as median (min–max). Sampling can miss a short-lived peak and
excludes the wrapper and any worker processes. The Kotlin compiler ran in process.

| Mode | Profile total, s | Project configuration, s | App Kotlin, s | R8, s | VerifyKeys, ms | Sampled peak RSS, MiB |
|---|---:|---:|---:|---:|---:|---:|
| Plain | 31.51 | 3.31 | 1.45 | 6.96 | — | 2,356 (2,078–2,473) |
| Featured, no IR | 24.32 | 2.80 | 1.37 | 5.87 | 166 | 2,676 (2,004–2,779) |
| Featured, IR | 22.13 | 2.99 | 1.02 | 5.32 | 122 | 2,540 (1,948–2,646) |

Profiled starts include daemon startup, instrumentation and cold class loading.
Their ranges overlap, especially in RSS. The data do not establish a fixed memory
cost for IR. Gradle's task execution totals and the library Kotlin task sum overlap
under parallelism and can exceed wall time. They must not be added to the total.

## Why the shared daemon deserves a control

An initial exploratory run failed on the daemon's 134th build during the **plain**
project's `:feature0:compileKotlin` with `Compressed class space`. Immediately afterwards
`jcmd GC.heap_info` reported 1,856,475 KiB used out of a 4,194,304 KiB Java heap and
1,041,877 KiB of the 1,048,576 KiB compressed class space in use. The class loader
statistics counted 1,451,325 classes. The interrupted run was excluded in full.
All wall-time series above were repeated with a private daemon per case.

The [retention diagnostic](retention.csv) then isolated the effect of switching
projects. Each sequence used a new daemon, three warmup edits and 12 further changes
to a private function in one library. Counts below are after explicit GC at each
checkpoint. Metaspace includes the class space column.

| Projects used by one daemon | Classes at 0 edits | 6 edits | 12 edits | Class space, MiB | Metaspace, MiB |
|---|---:|---:|---:|---:|---:|
| Plain | 58,688 | 59,744 | 59,808 | 40.8 → 41.5 | 313.6 → 325.1 |
| Featured, no IR | 58,451 | 59,418 | 59,481 | 40.8 → 41.4 | 312.8 → 324.9 |
| Featured, IR | 58,670 | 59,644 | 59,704 | 40.9 → 41.5 | 313.1 → 323.8 |
| Three plain projects | 58,688 | 59,660 | 59,716 | 40.9 → 41.4 | 312.9 → 324.7 |
| Three Featured projects, both IR settings | 58,434 | 59,402 | 59,459 | 40.7 → 41.3 | 312.7 → 324.4 |
| Plain, no IR, IR in rotation | 87,361 | 203,042 | 318,269 | 60.7 → 219.9 | 454.2 → 1,568.5 |
| Three plain projects, two with an extra buildscript JAR | 87,888 | 204,297 | 319,767 | 61.0 → 220.9 | 455.1 → 1,577.4 |

The final control adds a 133-byte JAR containing only `probe.txt` to two buildscript
classpaths. The projects use no Featured plugins or runtime. Their initial APK and
DEX sizes match the plain control. The same retention pattern occurs when only the
buildscript classpath changes. These results rule out the need for Featured to
trigger the pattern in this environment. They do not identify which part of the
toolchain retains the class loaders or establish that a normal single-project build
will encounter the failure. Use isolated benchmark registries to limit accumulation.
