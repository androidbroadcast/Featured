# Featured benchmarks

[2.0.0-rc01 build results](results/2026-12-30/rc01.md) · [Published alpha04 baseline](results/2026-12-30/alpha04.md) · [Gradle and R8 protocol](builds.md)

The [runtime measurements](results/2026-12-22/runtime.md) and
[original build results](results/2026-12-22/builds.md) cover **2.0.0-alpha01**.
The RC report covers build costs and minified artifacts only.

The benchmark projects live outside the repository build. By default they resolve Featured from Maven Central,
use the repository's version catalog and never substitute the source checkout. Keep each output
directory outside the checkout so that the generated consumers stay out of Spotless and source indexing.

Use Python 3.10+, the repository Gradle Wrapper, JDK 17 and the Android SDK with platform 37.
Examples use a POSIX shell from the repository root on macOS. Use a new output path for each command.
The first Gradle run can download dependencies. Pass `--offline` once they are cached.

## Replay the original JVM experiment

This separate experiment uses JDK 21, Kotlin compiler 2.4.21 targeting JVM 17, stdlib 2.3.0
and coroutines 1.11.0. It uses `generatedParam` to reproduce the original workload.
The [source](replay/Perf.kt) is the formatted benchmark. Pass `--source /path/to/Perf.kt`
to compile the original file directly. The script downloads the compiler and dependencies
from Maven Central with curl, checks the output and records the three forks in one CSV.

```sh
work=$(mktemp -d)
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
export PATH="$JAVA_HOME/bin:$PATH"
python3 -B benchmarks/replay.py --out "$work/replay"
python3 -B benchmarks/summarize.py "$work/replay/replay.csv"
```

## Generated declarations on JVM and Android

The [KMP consumer](runtime/model/build.gradle.kts) declares one group of 10, 50, 100 or
1,000 flags through the published plugin. The [same workload](runtime/model/src/commonMain/kotlin/bench/RuntimeBench.kt)
runs on both platforms. This is a QA consumer with the overrides artifact. The Android app
uses a minified, non-debuggable release build signed with the local debug key.
It has its own [instrumentation](runtime/app/src/main/kotlin/bench/Probe.kt) and no network dependency.

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
export PATH="$JAVA_HOME/bin:$PATH"
work=$(mktemp -d)
python3 -B benchmarks/runtime.py --platform jvm --sizes 50 --forks 5 --out "$work/jvm"
python3 -B benchmarks/summarize.py "$work/jvm/jvm.csv"
```

For Android, use a dedicated test device or an allocated emulator with its serial and ADB
server environment set. The default transport is `simlock adb`. On an independently managed
test device supply `--transport adb`. The runner replaces only its own package
(`dev.androidbroadcast.featured.benchmark`) and requests ART compilation in `speed` mode.

```sh
python3 -B benchmarks/runtime.py --platform both --device "$ANDROID_SERIAL" \
  --sizes 10 50 100 1000 --forks 5 --out "$work/runtime"
python3 -B benchmarks/summarize.py "$work/runtime/jvm.csv" "$work/runtime/android.csv"
```

To separate building from measurement, add `--build-only` to the first command, then repeat it
without that switch using `--built "$work/runtime/projects"` and a new `--out` directory.
The build step finishes for every size before timing begins. Keep other builds and emulators
idle during collection. For a device comparison, record the model, OS build, ABI, compilation
mode and power conditions. Keep simulator and physical device samples separate.

Each process checks source selection, read sums, each subscriber's value sequence and the
presence of all rounds. Timings cover batches of operations. The summary uses the median
and inclusive p90 of per-operation batch means. It omits p90 for fewer than ten observations.
For allocated bytes the generated workload averages the seven equally sized batches within a
process before taking the median across processes. Missing counters produce blank cells.
The replay preserves the original median across all rounds.

### Optional comparison with a development core

The following comparison keeps the published plugin and overrides fixed. Only the second
project resolves `featured-core` and its target artifacts exclusively from an isolated
Maven directory. Both projects must use the same coordinates. The runner checks the
candidate JVM JAR against that directory, alternates which build runs first and writes
the second project's measurements to separate `*-candidate.csv` files.

```sh
./gradlew --max-workers=4 -Dmaven.repo.local="$work/local" :core:publishToMavenLocal
python3 -B benchmarks/runtime.py --platform both --device "$ANDROID_SERIAL" --sizes 50 \
  --forks 6 --compare-core "$work/local" --out "$work/paired"
python3 -B benchmarks/summarize.py --paired "$work/paired/jvm.csv" "$work/paired/jvm-candidate.csv"
python3 -B benchmarks/summarize.py --paired "$work/paired/android.csv" "$work/paired/android-candidate.csv"
```
