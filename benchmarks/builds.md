# Gradle, Kotlin IR and Android shrinker measurements

[RC results and budget](results/2026-12-30/rc01.md) · [Published alpha04](results/2026-12-30/alpha04.md)

[Historical alpha01 results and raw data](results/2026-12-22/builds.md) · [Runtime benchmarks](README.md)

Use the [benchmark prerequisites](README.md) with JDK 17. The tools run through the
repository wrapper in fresh standalone directories. The build fixture targets published
**2.0.0-alpha04** by default and Kotlin 2.4.21. Give each command a new output directory outside
the checkout. Keep other builds idle. Use `--offline` once the required inputs are cached.
Build Tools 37.0.0 supplies `dexdump` for the artifact checks.

## What is compared

The [generator](fixture.py) creates 49 JVM libraries and one minified Android app. The
app consumes all libraries directly. Libraries 10–48 also depend on two libraries each,
creating repeated paths to the same producers. AndroidX Activity 1.13.0 supplies a real
external AAR and transitive dependencies. The release build uses R8, resource shrinking
and a local debug signature. All three builds use the same graph of consumer modules,
Android dependencies and Kotlin toolchain.

| Mode | App and library code |
|---|---|
| `plain` | Handwritten map lookups, parsing and equivalent constants. No Featured plugins or library dependencies. |
| `no-ir` | Generated declarations, published core, Gradle plugin and key verification. The optional Kotlin IR plugin is disabled. |
| `ir` | The same declarations and reads with the matching IR plugin enabled. |

Four gates belong to the app. Each remaining key has one library owner, distributed
round-robin. At 50 flags, 46 libraries declare one Int each. Empty producers are retained
so graph size stays constant. The number of forced call sites is fixed at two. Scaling
N increases the number of dynamic parameters. The difference between `plain` and
`no-ir` includes the generated source, dependencies, compilation and R8 work. The
comparison between `no-ir` and `ir` isolates enabling the compiler plugin in this graph.

## Matched release check

For each of three blocks, start a separate daemon for each consumer. Rotate the
order between blocks. Each of the nine independent projects gets an empty task
cache and new outputs. Keep that project's daemon across the same seven cases.
The two warmups **per case** are discarded. Four recorded iterations per block
give twelve observations per mode and case. This models one developer staying
in the same project throughout a session.

```sh
work=$(mktemp -d)
python3 -B benchmarks/builds.py --order session --sizes 50 --warmups 2 --runs 4 --out "$work/session"
python3 -B benchmarks/summarize_builds.py "$work/session/builds.csv" > "$work/summary.csv"
python3 -B benchmarks/diagnose.py --sizes 50 --scans 6 --profiles 3 --edits 3 --unchanged 6 --out "$work/phases"
python3 -B benchmarks/diagnose.py --sizes 50 --large --scans 6 --profiles 0 --out "$work/large"
python3 -B benchmarks/proof.py --sizes 50 --out "$work/artifacts"
```

Use `--version` to select a published version. Before uploading a candidate, add
`--repo /absolute/path/to/isolated/stage` alongside `--version` to **each**
measurement command. In that case the Featured consumers resolve the two plugins
and libraries exclusively from the specified repository. The plain consumer
never resolves Featured. The summary records median, min, max and paired changes
in milliseconds and percent. Pair by block and iteration within the same case.
Use `median_delta_plain_pct` for the percentage change in the median relative
to the plain application on the same host. The `paired_delta_plain_pct` column
takes the median of the individual percentage changes instead. The corresponding
`no_ir` columns isolate the IR switch. Treat profiling and artifact checks as
separate experiments. Avoid concurrent builds or instrumentation during the timing series.

Use `--unchanged 6` for six separate no-change profiles per mode after
two warmups on a fresh daemon. The command checks configuration reuse and
task outcomes. Only Android's release lint check may execute. The HTML
profiler reports time even for tasks which check their inputs and stay up
to date. The Kotlin and generator columns sum those task times across all
50 modules. The profiler adds overhead and parallel tasks can overlap.
Keep this experiment separate from the timed release comparison.

On Linux, `host_steal_pct` records the fraction of aggregate CPU ticks the
hypervisor withheld from the VM during a build. It uses two reads of
`/proc/stat` outside the elapsed timer. The field is empty when unavailable
and absent from earlier CSVs. It describes the whole VM and helps identify
contention. Do not subtract it from elapsed time or drop slow iterations.

On Linux, `daemon_cpu_ms` samples user and system CPU time for the Gradle
daemon from `/proc/PID/stat` outside the elapsed timer. The private daemon
registry identifies the active JVM. A missing process, reset or changed PID or
start tick leaves the field empty. This sums work across JVM threads, including
in-process Kotlin compilation and R8. It excludes the wrapper and other processes.
The value can exceed elapsed time. Only the rotating RC diagnostic included this
field. Avoid using it to adjust a budget comparison.

For a JIT diagnostic repeat the entire session series in a new directory with
`--large-code-cache`. This passes `-XX:ReservedCodeCacheSize=512m` to **all**
Gradle daemons, including the handwritten project. It keeps the 4 GiB Java heap,
the consumer code, the schedule and the budget unchanged. Each session tries
to record `jcmd Compiler.codecache` after the final build and before stopping
the process. A nonzero stop count means HotSpot suspended compilation at least
once. This final snapshot cannot identify the affected builds. Report the two
series separately, even if the original exceeded the time budget.

With `--order rotating`, each case shares one daemon across all three projects.
Look for `compiler-clean.txt`, `compiler-noop.txt` and the corresponding files
for the other requested cases in the size directory. These report the JVM's
state after the last observation of each case. The rotation balances positions
within a round. It does not balance which project precedes each observation.
Check [transitions between projects](results/2026-12-30/rc01.md#the-previous-project-affects-the-comparison)
before comparing overall medians. The rotation is diagnostic.
Keep the time budget on the separate project sessions.

The `--large` control adds AppCompat and Material with their transitive graphs.
The two scan actions are timed separately. The edit profiles also record
configuration, compilation, R8 and task execution. Compilation is a sum across
workers, so it can exceed elapsed time. The memory experiment samples peak RSS
of the Gradle daemon with in-process Kotlin compilation, excluding the wrapper
and external processes.

### 2.0.0-rc01 time budget

Set before timing the candidate, using [12 observations per mode on
alpha04](results/2026-12-30/alpha04.md) and the spread across three daemon
lifetimes. Compare each Featured mode independently with the handwritten app
in **the same candidate run**. Use the ratio of the two unrounded median elapsed
times. Keep all measurements and report the full range.

| Case | Maximum increase | Basis in the baseline |
|---|---:|---|
| Clean | 20% | Pooled increases below 4%, with shifts across blocks |
| No change, with or without configuration cache | 30% | Up to 21.6% on a short build, about 0.9 seconds |
| Restore after clean | 30% | Individual times ranged from 3.84 to 10.72 seconds across modes |
| Private body or public ABI | 25% | Largest pooled increase 13.9%, with changing direction between blocks |
| Rename a key | 70% | 49.1–56.0% across the two modes, with different invalidation paths |

```sh
python3 -B benchmarks/summarize_builds.py --check-budget "$work/session/builds.csv" > "$work/summary.csv"
```

This checks all 14 limits on one 50-flag, 50-module series. Pass the original
CSV from `--order session --runs 4`. Its row order distinguishes nine project
sessions from a diagnostic that rotates projects within the same daemon.
Reordered rows, missing cases, missing rounds, a daemon restart or a median
above any limit fail the command.
Investigate any failure before publication. Keep the original result visible
when repeating an experiment. These limits apply to this fixture and schedule.

## Wall time and caches

```sh
work=$(mktemp -d)
python3 -B benchmarks/builds.py --sizes 50 --warmups 2 --runs 6 --out "$work/main"
python3 -B benchmarks/builds.py --order blocked --sizes 50 --warmups 2 --runs 6 --out "$work/steady50"
python3 -B benchmarks/builds.py --order blocked --sizes 10 100 1000 --warmups 2 --runs 3 --out "$work/scale"
python3 -B benchmarks/summarize_builds.py "$work/main/builds.csv"
python3 -B benchmarks/summarize_builds.py "$work/steady50/builds.csv" "$work/scale/builds.csv"
```

For a quick check, select `--cases clean noop` and `--runs 1`. The first assemble
prepares dependencies outside the measurement. Every timed call is offline. The runner
rotates the three projects and uses four workers, parallel Gradle execution, a 4 GiB
heap and in-process Kotlin compilation. Each case starts with a fresh daemon for its
warmups. The wrapper uses a private registry inside the generated directory and stops
only that registry's daemons at the end of the case. A restart in a timed round
invalidates the series. The elapsed time includes wrapper startup,
configuration, tasks, shrinking and packaging when applicable. It excludes input edits,
output validation and ZIP inspection. Every row records cache outcomes and a daemon-start
indicator. The summary also gives the median of within-round differences. This can
differ from subtracting two medians.

The second series uses `--order blocked`. Each mode runs all its warmups and measurements
for one case consecutively before switching projects. This avoids paying for switching
between consumers with different plugin classpaths in every iteration. It is also more
exposed to host drift. The two schedules are reported separately.

For the historical per-case comparison, `--order isolated` runs each mode on its own
fresh daemon. After each batch the private daemon stops. The order rotates across
three blocks so every mode runs first, second and third once per case. With the
settings below each batch has four warmups and four measurements. CSV rounds
1–4, 5–8 and 9–12 correspond to those three blocks. This costs more time but
avoids switching plugin classpaths inside a measured daemon.

```sh
python3 -B benchmarks/builds.py --order isolated --sizes 50 --warmups 4 --runs 4 --out "$work/isolated"
python3 -B benchmarks/summarize_builds.py "$work/isolated/builds.csv"
```

The clean build control reverses the order of the flag counts and takes six
measurements at each size. Keep it separate from the original observations.

```sh
python3 -B benchmarks/builds.py --order blocked --sizes 1000 100 50 10 --cases clean \
  --warmups 2 --runs 6 --out "$work/reverse"
python3 -B benchmarks/summarize_builds.py "$work/reverse/builds.csv"
```

To compare just the compiler switch, keep the same Gradle plugins loaded in both
consumers. The pair runs in alternating AB/BA order to balance the first position.

```sh
python3 -B benchmarks/builds.py --ir-pair --sizes 50 --warmups 2 --runs 6 --out "$work/ir-pair"
python3 -B benchmarks/summarize_builds.py --ir-pair "$work/ir-pair/builds.csv"
```

| Case | Input before `:app:assembleRelease` | Configuration cache | Task output cache |
|---|---|---|---|
| `clean` | `clean` | Reused after warmup | Off |
| `noop` | Unchanged | Reused | Off |
| `no-cc` | Unchanged | Off | Off |
| `restore` | `clean` after populating each project's own local cache | Reused | On |
| `body` | Change a private function body in feature0 | Reused | Off |
| `abi` | Add or rename a public function in feature0 | Reused | Off |
| `key` | Rename a key in the library DSL or the handwritten baseline lookup | Observed per run | Off |

Gradle's configuration cache and UP-TO-DATE tasks are distinct from FROM-CACHE
restoration. A real DSL edit also changes a Kotlin build script. Its cost includes
reconfiguration and possible Kotlin DSL compilation. The baseline edits a Kotlin source
file. Each verification report must contain exactly N unique keys including the four app
gates. For every body and ABI edit the runner disassembles the changed JAR and
checks the new bytecode. A renamed key must reach both the JAR and the key
report. On a Featured build an ordinary source edit reruns indexing, while the
normalized key report stays up to date. A key change reruns generation and
verification. The restore check requires compilation and R8 to load from the
cache, along with generation, indexing and verification when Featured is enabled.

The runner checks every Kotlin task against the fixture graph. A private edit
recompiles feature0 only. A public ABI change also reaches the app and seven
libraries that consume feature0. A generated key rename has the same reach in
this fixture, while the handwritten lookup changes only a function body.

## Verification cost and memory

```sh
python3 -B benchmarks/diagnose.py --sizes 50 --scans 6 --profiles 3 --out "$work/diagnostics"
python3 -B benchmarks/diagnose.py --sizes 10 100 1000 --scans 6 --profiles 0 --out "$work/scaling"
```

These are separate diagnostic runs. Both caches are disabled for scans and
clean profiles. The [init script](scan.gradle) records the classpath and times
the two real actions in a prepared graph. Gradle's `--rerun` selects
`:app:indexFeaturedClasspathRelease` for archive traversal, ASM annotation reads
and writing the normalized index, then `:app:verifyFeaturedKeysRelease` for key
checks and report generation. The Gradle profile includes task bookkeeping and
the diagnostic hooks. Class counts and uncompressed bytes are collected afterwards
using the file types visited by the indexer. Two warmups precede six recorded
scans per mode.

Use `--edits 3` for two warmups followed by three instrumented key renames
on a separate daemon per mode. Stop the preparation daemon first. A diagnostic
run alternating all three projects on one daemon exhausted HotSpot's code
cache and temporarily disabled JIT compilation. Check `jcmd <pid> Compiler.codecache`
if a long-running experiment suddenly slows down. When available, the session
and rename runners capture these counters in `compiler-<mode>.txt` after the
last timed build on each daemon. Rename profiles use the
configuration cache and disable the task output cache. Compare
the resulting `rename.csv` with the uninstrumented `key` case. A Kotlin DSL
edit can invalidate configuration even when the classpath index is small.

The clean profiles use a new single-use Gradle daemon per run. The script samples that
daemon's RSS via `ps` about every 100 ms from the first observed PID until completion.
This is a sampled lower bound on peak resident memory. It excludes the wrapper,
external worker processes and system caches. Kotlin runs in the daemon. The Gradle
profile's absolute durations include diagnostic overhead. Library compile task times
overlap under parallel execution, so their sum is never treated as elapsed wall time.

### Retained classes after repeated compiles

```sh
python3 -B benchmarks/retention.py --edits 12 --out "$work/retention"
```

An exploratory run exhausted the daemon's compressed class space after alternating
projects and tasks for more than 130 builds. The failure occurred while compiling
the plain project. This triggered separate investigation and the per-case isolation
above. The retention experiment runs one daemon per sequence, warms up with three
private function edits and records HotSpot counters at zero, six and twelve more edits.
It checks each mode separately, then rotates three plain copies, three Featured
projects and a mixed set. The last control alternates three plain projects. Two
of those put a JAR containing only a text file on the buildscript classpath.
It contains no code or plugins and the app's dependency graph stays unchanged.
Use `--series plain-classpaths` to repeat just this control.
JDK 17 `jcmd` reads the owning daemon's heap and class loader counters before and after
an explicit GC. Those builds are excluded from all elapsed-time comparisons.

## Does code survive R8?

```sh
python3 -B benchmarks/proof.py --sizes 10 50 100 1000 --out "$work/proof"
cat "$work/proof/50/ir.dex.txt" "$work/proof/50/unguarded.dex.txt"
diff -u "$work/proof/50/no-ir.javap" "$work/proof/50/ir.javap"
```

The last command should show a difference. The [app declaration](consumer/app/build.gradle.kts)
sets the guarded flag's default to true and applies `forceFor("release", false)`. The
generated activity calls `guardedPath()` under `if (reader.isGuardedEnabled())`.
The IR transform can remove that call in the caller's bytecode. The private method
declaration may still exist before R8. R8 must also remove the fixed-off branch when the Kotlin caller still invokes the getter.
This release has no Featured assume-values
rules for ordinary defaults. The key report is `app/build/featured/release/keys.txt`.

The proof checks `javap -c -p` before shrinking and exact `const-string` operands from
**every** DEX after shrinking. The [shared DEX reader](../scripts/android_dex.py) checks for
incomplete disassembly, malformed instructions and duplicate entries. APK bytes are the size of the signed ZIP. DEX bytes
are the sum of uncompressed DEX sizes. Class bytes cover the app and 49 project JARs
before shrinking. The unique markers make the observable side effect detectable
after inlining. A name missing from `mapping.txt` alone cannot distinguish inlining,
renaming and elimination.

| Marker | Plain | No IR | IR | IR forced on | IR with unguarded call |
|---|---|---|---|---|---|
| `PROBE_GUARDED_4287` | Absent | Absent | Absent | Present | Present |
| `PROBE_ALWAYS_8146` | Present | Present | Present | Present | Present |
| `PROBE_DYNAMIC_3901` | Present | Present | Present | Present | Present |
| `PROBE_FALLBACK_7734` | Absent | Present | Present | Present | Present |

The script switches the release force to true, restores it, then adds a direct call
outside the guard. The unguarded artifact must fail the removal assertion. After
restoring the sources the same assertion must pass again. Missing caller bytecode,
APK, DEX or positive controls fail the check. The fallback uses `DefaultOnly` and
must remain a dynamic accessor in the Featured builds.

## Execute the artifacts

```sh
python3 -B benchmarks/device.py --proof "$work/proof" --device "$ANDROID_SERIAL" \
  --sizes 50 10 100 1000 --runs 6 --out "$work/launch"
```

The [device runner](device.py) replaces only the test package `bench.app.buildprobe`.
It compiles each release in ART `speed` mode, force-stops that app, starts it with
`live=true` and `live=false`, checks logs for that PID and records launch time
and process PSS. At 50 flags the expected score is 2,128 with `rule.0=999`.
The dynamic marker follows the input. The forced-off branch never logs. R8 removes its marker with IR on and off. Both positive controls for that
branch must log. A cold process on a warmed OS page cache is a coarse integration
measurement. It includes activity creation, a view and rendering.
